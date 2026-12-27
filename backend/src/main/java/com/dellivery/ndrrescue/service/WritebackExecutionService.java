package com.dellivery.ndrrescue.service;

import com.dellivery.ndrrescue.client.TmsClient;
import com.dellivery.ndrrescue.entity.*;
import com.dellivery.ndrrescue.enums.*;
import com.dellivery.ndrrescue.repository.MessageRepository;
import com.dellivery.ndrrescue.safety.EncryptionService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.StringReader;
import java.net.URI;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

@Service
public class WritebackExecutionService {
    private final EntityManager entityManager;
    private final TmsClient tmsClient;
    private final TenantService tenantService;
    private final EncryptionService encryption;
    private final MessageRepository messages;
    private final ConversationMemoryService memory;

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    public WritebackExecutionService(
            EntityManager entityManager,
            TmsClient tmsClient,
            TenantService tenantService,
            EncryptionService encryption,
            MessageRepository messages,
            ConversationMemoryService memory
    ) {
        this.entityManager = entityManager;
        this.tmsClient = tmsClient;
        this.tenantService = tenantService;
        this.encryption = encryption;
        this.messages = messages;
        this.memory = memory;
    }

    @Transactional
    public String execute(Long tenantId, Long operationId) {
        return executeInternal(tenantId, operationId, false);
    }

    // Test-only caller: perform the same locked write-back immediately.
    // This bypasses the background scheduling interval, not the TMS rate limiter or retries.
    @Transactional
    public String executeForEvaluation(Long tenantId, Long operationId) {
        return executeInternal(tenantId, operationId, true);
    }

    private String executeInternal(Long tenantId, Long operationId, boolean immediate) {
        WritebackOperation initial = entityManager.find(
                WritebackOperation.class, operationId);
        if (initial == null) throw new IllegalArgumentException("Operation not found");

        Conversation conversation = entityManager.find(
                Conversation.class, initial.getConversation().getId(),
                LockModeType.PESSIMISTIC_WRITE);
        entityManager.refresh(conversation);
        Shipment shipment = conversation.getNdrEvent().getShipment();
        if (!shipment.getTenant().getId().equals(tenantId)) {
            throw new IllegalArgumentException("Operation not found");
        }
        entityManager.lock(shipment, LockModeType.PESSIMISTIC_WRITE);
        entityManager.refresh(shipment);

        WritebackOperation operation = entityManager.find(
                WritebackOperation.class, operationId, LockModeType.PESSIMISTIC_WRITE);
        entityManager.refresh(operation);

        if (operation.getStatus() != OperationStatus.PENDING
                && operation.getStatus() != OperationStatus.RETRY_PENDING) {
            return operation.getStatus().name();
        }
        LocalDateTime now = utcNow();
        if (!immediate && operation.getNextRetryAt() != null && operation.getNextRetryAt().isAfter(now)) {
            return "NOT_DUE";
        }
        OperationType type = operation.getOperationType();
        boolean optOut = type == OperationType.OPT_OUT;

        // STOP must be written even though the conversation is already locally closed.
        if (!optOut && (shipment.isOptedOut() || conversation.isHumanTakeover()
                || conversation.getState() != ConversationState.WRITEBACK_PENDING)) {
            return cancel(operation, now);
        }

        operation.setStatus(OperationStatus.IN_PROGRESS);
        operation.setAttemptCount(operation.getAttemptCount() + 1);
        auditWrite(conversation, operation, "WRITEBACK_ATTEMPT");

        Properties payload;
        Map<String, Object> verified;
        Map<String, Object> summary;
        Message successMessage;
        try {
            payload = decode(operation);
            String apiKey = tenantService.getApiKey(shipment.getTenant());
            String awb = shipment.getAwb();

            Map<String, Object> before = tmsClient.getShipment(apiKey, awb);
            if (!optOut) {
                if (Boolean.TRUE.equals(before.get("opted_out"))) {
                    markOptedOut(conversation, shipment, utcNow());
                    return cancel(operation, utcNow());
                }
                if (!Boolean.FALSE.equals(before.get("opted_out"))) {
                    throw new IllegalStateException("Opt-out status unavailable");
                }
            }

            // A fresh GET can reconcile a committed write after a lost response.
            // On a retry, exact target equality avoids unnecessary duplicate POSTs.
            boolean reconcile = (operation.getAttemptCount() > 1 || optOut
                    || type == OperationType.RTO_CONFIRMATION
                    || type == OperationType.PREPAID_CONVERSION)
                    && matches(type, payload, before)
                    && (type != OperationType.PREPAID_CONVERSION
                        || validLink(before.get("payment_link")) != null);

            Map<String, Object> written = Map.of();
            if (reconcile) {
                verified = before;
            } else {
                if (!optOut && !"NDR".equalsIgnoreCase(String.valueOf(before.get("status")))) {
                    throw new IllegalArgumentException("Shipment no longer eligible");
                }
                validateBeforeWrite(type, payload, apiKey);
                // Preserve the operation's original idempotency key and body on every write.
                written = write(type, payload, apiKey, awb, operation.getIdempotencyKey());
                verified = tmsClient.getShipment(apiKey, awb);
            }

            if (!matches(type, payload, verified)) {
                throw new IllegalStateException("Shipment verification failed");
            }
            if (!(verified.get("opted_out") instanceof Boolean)) {
                throw new IllegalStateException("Opt-out status unavailable");
            }

            String link = null;
            if (type == OperationType.PREPAID_CONVERSION
                    && !Boolean.TRUE.equals(verified.get("opted_out"))) {
                link = validLink(verified.get("payment_link"));
                if (link == null) link = validLink(written.get("payment_link"));
                if (link == null) throw new IllegalStateException("Payment link unavailable");
            }

            summary = safeSummary(type, payload, verified);
            successMessage = optOut || Boolean.TRUE.equals(verified.get("opted_out"))
                    ? null : buildSuccessMessage(conversation, type, payload, link);

        } catch (RuntimeException ex) {
            // Never persist exception text, remote response bodies, addresses or payment URLs.
            return retryOrFail(operation, conversation, optOut, ex);
        }

        // Apply local success only after all remote checks and message encryption passed.
        // Database failures here roll back the transaction; the next attempt reuses the same key.
        now = utcNow();
        if (verified.get("status") != null) {
            shipment.setStatus(String.valueOf(verified.get("status")));
        }
        if (type == OperationType.REATTEMPT) {
            shipment.setNextAttemptDate(LocalDate.parse(payload.getProperty("date")));
            shipment.setNextAttemptSlot(payload.getProperty("slot"));
        }
        if (type == OperationType.ADDRESS_UPDATE) {
            shipment.setPincode(payload.getProperty("pincode"));
        }
        if (type == OperationType.PREPAID_CONVERSION) {
            shipment.setPaymentMode("PREPAID_PENDING");
        }

        operation.setStatus(OperationStatus.SUCCEEDED);
        operation.setCompletedAt(now);
        operation.setNextRetryAt(null);
        operation.setLastError(null);
        operation.setLastHttpStatus(200);
        operation.setResponsePayload(summary);
        auditWrite(conversation, operation, "WRITEBACK_VERIFIED");

        if (optOut || Boolean.TRUE.equals(verified.get("opted_out"))) {
            markOptedOut(conversation, shipment, now);
        } else {
            conversation.setState(ConversationState.RESOLVED);
            conversation.setOutcome(outcome(type));
            conversation.setResolvedAt(now);
            conversation.setReminderAt(null);
            conversation.setLastMessageAt(now);
            conversation.getNdrEvent().setStatus(NdrStatus.CLOSED);
            memory.clear(conversation);
            if (successMessage != null) messages.save(successMessage);
        }
        return "SUCCEEDED";
    }

    private Properties decode(WritebackOperation operation) {
        String raw = encryption.decrypt(operation.getEncryptedRequestPayload());
        Properties payload = new Properties();
        if (operation.getOperationType() == OperationType.REATTEMPT) {
            // Backwards compatibility with queued requests from the previous service.
            payload.setProperty("date", extractField(raw, "date"));
            payload.setProperty("slot", extractField(raw, "slot"));
            payload.setProperty("note", "Customer confirmed via rescue agent");
        } else {
            try {
                payload.load(new StringReader(raw));
            } catch (Exception ex) {
                throw new IllegalArgumentException("Invalid operation payload");
            }
        }
        switch (operation.getOperationType()) {
            case REATTEMPT -> {
                try { LocalDate.parse(required(payload, "date")); }
                catch (DateTimeException ex) { throw new IllegalArgumentException("Invalid date"); }
                if (!required(payload, "slot").matches("morning|afternoon|evening")) {
                    throw new IllegalArgumentException("Invalid slot");
                }
            }
            case ADDRESS_UPDATE -> {
                required(payload, "line1");
                required(payload, "landmark");
                required(payload, "city");
                if (!required(payload, "pincode").matches("[1-9][0-9]{5}")) {
                    throw new IllegalArgumentException("Invalid pincode");
                }
            }
            case RTO_CONFIRMATION -> required(payload, "reason");
            case PREPAID_CONVERSION, OPT_OUT -> { }
        }
        return payload;
    }

    private void validateBeforeWrite(OperationType type, Properties payload, String apiKey) {
        if (type == OperationType.REATTEMPT) {
            LocalDate date = LocalDate.parse(payload.getProperty("date"));
            LocalDate today = com.dellivery.ndrrescue.agent.DeliveryCalendar.today();
            if (date.isBefore(today) || date.isAfter(today.plusDays(3))
                    || date.getDayOfWeek() == DayOfWeek.SUNDAY) {
                throw new IllegalArgumentException("Delivery date no longer available");
            }
        } else if (type == OperationType.ADDRESS_UPDATE) {
            Map<String, Object> pin = tmsClient.checkPincode(apiKey, payload.getProperty("pincode"));
            if (!Boolean.TRUE.equals(pin.get("valid"))
                    || !Boolean.TRUE.equals(pin.get("serviceable"))) {
                throw new IllegalArgumentException("Pincode not serviceable");
            }
        }
    }

    private Map<String, Object> write(OperationType type, Properties p, String key,
                                      String awb, String idempotencyKey) {
        return switch (type) {
            case REATTEMPT -> tmsClient.scheduleReattempt(key, awb,
                    p.getProperty("date"), p.getProperty("slot"),
                    p.getProperty("note"), idempotencyKey);
            case ADDRESS_UPDATE -> tmsClient.updateAddress(key, awb,
                    p.getProperty("line1"), p.getProperty("landmark"),
                    p.getProperty("city"), p.getProperty("pincode"), idempotencyKey);
            case PREPAID_CONVERSION -> tmsClient.convertToPrepaid(key, awb, idempotencyKey);
            case RTO_CONFIRMATION -> tmsClient.confirmRto(key, awb,
                    p.getProperty("reason"), idempotencyKey);
            case OPT_OUT -> tmsClient.optOut(key, awb, idempotencyKey);
        };
    }

    private boolean matches(OperationType type, Properties p, Map<String, Object> state) {
        return switch (type) {
            case REATTEMPT -> state.get("next_attempt") instanceof Map<?, ?> attempt
                    && p.getProperty("date").equals(String.valueOf(attempt.get("date")))
                    && p.getProperty("slot").equalsIgnoreCase(String.valueOf(attempt.get("slot")));
            case ADDRESS_UPDATE -> state.get("address") instanceof Map<?, ?> address
                    && p.getProperty("line1").equals(address.get("line1"))
                    && p.getProperty("landmark").equals(address.get("landmark"))
                    && p.getProperty("city").equals(address.get("city"))
                    && p.getProperty("pincode").equals(String.valueOf(address.get("pincode")));
            case PREPAID_CONVERSION -> "PREPAID_PENDING".equalsIgnoreCase(
                    String.valueOf(state.get("payment_mode")));
            case RTO_CONFIRMATION -> "RTO_CONFIRMED".equalsIgnoreCase(String.valueOf(state.get("status")));
            case OPT_OUT -> Boolean.TRUE.equals(state.get("opted_out"));
        };
    }

    private Map<String, Object> safeSummary(OperationType type, Properties p, Map<String, Object> state) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("verified", true);
        result.put("action", type.name());
        result.put("opted_out", Boolean.TRUE.equals(state.get("opted_out")));
        switch (type) {
            case REATTEMPT -> {
                result.put("date", p.getProperty("date"));
                result.put("slot", p.getProperty("slot"));
            }
            case ADDRESS_UPDATE -> result.put("address_verified", true);
            case PREPAID_CONVERSION -> result.put("payment_mode", "PREPAID_PENDING");
            case RTO_CONFIRMATION -> result.put("rto_confirmed", true);
            case OPT_OUT -> { }
        }
        return result;
    }

    private ConversationOutcome outcome(OperationType type) {
        return switch (type) {
            case REATTEMPT -> ConversationOutcome.REATTEMPT_SCHEDULED;
            case ADDRESS_UPDATE -> ConversationOutcome.ADDRESS_UPDATED;
            case PREPAID_CONVERSION -> ConversationOutcome.PREPAID_PENDING;
            case RTO_CONFIRMATION -> ConversationOutcome.RTO_CONFIRMED;
            case OPT_OUT -> ConversationOutcome.OPTED_OUT;
        };
    }

    private Message buildSuccessMessage(Conversation c, OperationType type, Properties p, String link) {
        String safe;
        String privateText = null;
        switch (type) {
            case REATTEMPT -> {
                String when = p.getProperty("date") + ", " + p.getProperty("slot");
                safe = say(c, "Your delivery has been rescheduled successfully for " + when + " slot.",
                        "Aapki delivery " + when + " slot ke liye reschedule ho gayi hai.",
                        "आपकी डिलीवरी " + when + " स्लॉट के लिए तय हो गई है।",
                        "உங்கள் டெலிவரி " + when + " நேரத்திற்கு மாற்றப்பட்டுள்ளது.");
            }
            case ADDRESS_UPDATE -> {
                safe = say(c, "Your corrected address and landmark have been saved successfully.",
                        "Aapka naya address aur landmark update ho gaya hai.",
                        "आपका सही पता और लैंडमार्क अपडेट हो गया है।",
                        "உங்கள் திருத்திய முகவரியும் அடையாள இடமும் புதுப்பிக்கப்பட்டது.");
                privateText = safe + "\n" + p.getProperty("line1") + ", "
                        + p.getProperty("landmark") + ", " + p.getProperty("city")
                        + " " + p.getProperty("pincode");
            }
            case PREPAID_CONVERSION -> {
                safe = say(c, "Your official prepaid payment link is ready. Payment is still pending. Never share your OTP or PIN.",
                        "Aapka official prepaid payment link ready hai. Payment abhi pending hai. OTP ya PIN share na karein.",
                        "आपका आधिकारिक प्रीपेड भुगतान लिंक तैयार है। भुगतान अभी बाकी है। OTP या PIN साझा न करें।",
                        "அதிகாரப்பூர்வ முன்பண இணைப்பு தயார். பணம் இன்னும் செலுத்தப்படவில்லை. OTP அல்லது PIN பகிர வேண்டாம்.");
                privateText = safe + "\n" + link;
            }
            case RTO_CONFIRMATION -> safe = say(c, "Your return-to-sender request is confirmed. Thank you.",
                    "Parcel sender ko wapas bhejne ki request confirm ho gayi hai. Shukriya.",
                    "पार्सल वापस भेजने का अनुरोध पुष्टि हो गया है। धन्यवाद।",
                    "பார்சலை அனுப்புநருக்கு திருப்பி அனுப்பும் கோரிக்கை உறுதிசெய்யப்பட்டது. நன்றி.");
            default -> throw new IllegalStateException("No outbound message for opt-out");
        }
        Message message = new Message();
        message.setConversation(c);
        message.setSender(MessageSender.AGENT);
        message.setMaskedText(safe);
        message.setDetectedLanguage(c.getLanguage());
        if (privateText != null) message.setEncryptedText(encryption.encrypt(privateText));
        return message;
    }

    private String validLink(Object value) {
        if (!(value instanceof String link) || link.isBlank()) return null;
        try {
            URI uri = URI.create(link);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && uri.getUserInfo() == null ? link : null;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private void auditWrite(Conversation c, WritebackOperation op, String action) {
        AuditLog audit = new AuditLog();
        audit.setTenant(c.getNdrEvent().getShipment().getTenant());
        audit.setConversation(c);
        audit.setActor("WORKER");
        audit.setAction(action);
        audit.setEntityType("WRITEBACK");
        audit.setEntityId(String.valueOf(op.getId()));
        audit.setDetails(Map.of("status", op.getStatus().name(),
                "attempt", op.getAttemptCount(), "operation_type", op.getOperationType().name()));
        entityManager.persist(audit);
    }

    private String retryOrFail(WritebackOperation operation, Conversation c,
                               boolean optOut, RuntimeException ex) {
        LocalDateTime now = utcNow();
        operation.setLastError(ex.getClass().getSimpleName());
        if (ex instanceof IllegalArgumentException
                || operation.getAttemptCount() >= operation.getMaxAttempts()) {
            operation.setStatus(OperationStatus.FAILED);
            operation.setCompletedAt(now);
            operation.setNextRetryAt(null);
            if (!optOut) {
                c.setState(ConversationState.ESCALATED);
                c.setOutcome(ConversationOutcome.ESCALATED);
                c.setReminderAt(null);
                Message unavailable = new Message();
                unavailable.setConversation(c);
                unavailable.setSender(MessageSender.AGENT);
                unavailable.setDetectedLanguage(c.getLanguage());
                unavailable.setMaskedText(say(c,
                        "I could not verify the delivery change. Our support team will review it.",
                        "Delivery change verify nahi ho paya. Support team review karegi.",
                        "डिलीवरी बदलाव की पुष्टि नहीं हो सकी। सहायता टीम इसकी समीक्षा करेगी।",
                        "டெலிவரி மாற்றத்தை உறுதிப்படுத்த முடியவில்லை. உதவிக் குழு அதை பரிசீலிக்கும்."));
                messages.save(unavailable);
            }
            // Failed remote STOP is visible in operations; local suppression stays active.
            auditWrite(c, operation, "WRITEBACK_FAILED");
            return "FAILED";
        }
        long delay = Math.min(300L, 15L * (1L << Math.min(operation.getAttemptCount() - 1, 5)));
        operation.setStatus(OperationStatus.RETRY_PENDING);
        operation.setNextRetryAt(now.plusSeconds(delay));
        auditWrite(c, operation, "WRITEBACK_RETRY");
        return "RETRY_PENDING";
    }

    private String cancel(WritebackOperation operation, LocalDateTime now) {
        operation.setStatus(OperationStatus.CANCELLED);
        operation.setCompletedAt(now);
        operation.setNextRetryAt(null);
        auditWrite(operation.getConversation(), operation, "WRITEBACK_CANCELLED");
        return "CANCELLED";
    }

    private void markOptedOut(Conversation c, Shipment shipment, LocalDateTime now) {
        shipment.setOptedOut(true);
        c.setState(ConversationState.OPTED_OUT);
        c.setOutcome(ConversationOutcome.OPTED_OUT);
        c.setResolvedAt(now);
        c.setReminderAt(null);
        c.getNdrEvent().setStatus(NdrStatus.CLOSED);
        memory.clear(c);
    }

    private static String required(Properties p, String field) {
        String value = p.getProperty(field);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing operation field");
        return value;
    }

    private String extractField(String raw, String field) {
        var matcher = Pattern.compile("\"" + Pattern.quote(field)
                + "\"\\s*:\\s*\"([^\"]+)\"").matcher(raw);
        if (!matcher.find()) throw new IllegalArgumentException("Missing operation field");
        return matcher.group(1);
    }

    private static LocalDateTime utcNow() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    private static String say(Conversation c, String en, String he, String hi, String ta) {
        return switch (String.valueOf(c.getLanguage()).toLowerCase(Locale.ROOT)) {
            case "hinglish", "hi-en" -> he;
            case "hi" -> hi;
            case "ta" -> ta;
            default -> en;
        };
    }
}