package com.dellivery.ndrrescue.service;

import com.dellivery.ndrrescue.client.TmsClient;
import com.dellivery.ndrrescue.entity.Conversation;
import com.dellivery.ndrrescue.entity.Message;
import com.dellivery.ndrrescue.entity.Tenant;
import com.dellivery.ndrrescue.enums.EventSource;
import com.dellivery.ndrrescue.enums.MessageSender;
import com.dellivery.ndrrescue.enums.OperationStatus;
import com.dellivery.ndrrescue.repository.ConversationRepository;
import com.dellivery.ndrrescue.repository.MessageRepository;
import com.dellivery.ndrrescue.repository.WritebackOperationRepository;
import com.dellivery.ndrrescue.safety.EncryptionService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
@ConditionalOnProperty(name = "eval.enabled", havingValue = "true")
public class EvaluationConversationService {
    private final TmsClient tms;
    private final TenantService tenants;
    private final NdrIngestionService ingestion;
    private final ConversationService conversations;
    private final CustomerMessageService customerMessages;
    private final ConversationRepository conversationRepository;
    private final MessageRepository messages;
    private final WritebackOperationRepository operations;
    private final WritebackExecutionService execution;
    private final EncryptionService encryption;
    private final JdbcTemplate jdbc;

    // Avoid duplicate starts and concurrent messages for the same in-process session.
    // The write-back worker also takes database locks, including when its scheduler races.
    private final Object[] startLocks = locks();
    private final Object[] messageLocks = locks();

    private record Session(String publicId, String conversationId, Long tenantId) {}

    public EvaluationConversationService(TmsClient tms, TenantService tenants,
            NdrIngestionService ingestion, ConversationService conversations,
            CustomerMessageService customerMessages, ConversationRepository conversationRepository,
            MessageRepository messages, WritebackOperationRepository operations,
            WritebackExecutionService execution, EncryptionService encryption, JdbcTemplate jdbc) {
        this.tms = tms;
        this.tenants = tenants;
        this.ingestion = ingestion;
        this.conversations = conversations;
        this.customerMessages = customerMessages;
        this.conversationRepository = conversationRepository;
        this.messages = messages;
        this.operations = operations;
        this.execution = execution;
        this.encryption = encryption;
        this.jdbc = jdbc;
    }

    public Map<String, Object> start(String awb, String apiKey) {
        if (awb == null || !awb.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,127}")) {
            throw new IllegalArgumentException("Invalid AWB");
        }
        if (apiKey == null || apiKey.isBlank() || apiKey.length() > 1024) {
            throw new IllegalArgumentException("Invalid sandbox key");
        }
        synchronized (stripe(startLocks, apiKey)) {
            // Look up this exact shipment using the caller's key. Never use a default key.
            List<Map<String, Object>> found = tms.getNdrEventsByAwb(apiKey, awb, "open");
            if (found.isEmpty()) {
                // Supports idempotent starts for already closed, previously imported NDRs.
                found = tms.getNdrEventsByAwb(apiKey, awb, "closed");
            }
            Map<String, Object> event = found.stream()
                    .filter(e -> awb.equals(String.valueOf(e.get("awb"))))
                    .max(Comparator.<Map<String, Object>, String>comparing(
                            e -> String.valueOf(e.getOrDefault("attempted_at", "")))
                            .thenComparingInt(e -> e.get("attempt_no") instanceof Number n
                                    ? n.intValue() : 0))
                    .orElseThrow(NoSuchElementException::new);

            // The targeted sandbox request above already authenticated this API key.
            Tenant tenant = tenants.registerEvaluationTenant(apiKey);
            Long tenantId = tenant.getId();
            Long eventId = ingestion.ingest(tenantId, event, pullSource()).getId();
            String internalId = conversations.startConversation(tenantId, eventId);
            Session session = getOrCreateSession(internalId, tenantId);
            synchronized (stripe(messageLocks, session.conversationId())) {
                // Return only outbound text, never keys, customer inputs or internal fields.
                return Map.of("conversation_id", session.publicId(),
                        "messages", outboundAfter(session, 0L));
            }
        }
    }

    public Map<String, Object> receive(String publicId, String text) {
        if (text == null || text.isBlank() || text.length() > 4000) {
            throw new IllegalArgumentException("Invalid message");
        }
        Session session = findSession(publicId);
        synchronized (stripe(messageLocks, session.conversationId())) {
            validateSession(session);
            long lastId = messages.findByConversationIdOrderByCreatedAtAscIdAsc(session.conversationId())
                    .stream().mapToLong(Message::getId).max().orElse(0L);

            // Customer processing is its own transaction. A confirmed operation is committed
            // before calling the worker, so the worker can use its ordinary locking/verification.
            customerMessages.process(session.tenantId(), session.conversationId(), text);
            finishPendingWrites(session);
            return Map.of("messages", outboundAfter(session, lastId));
        }
    }

    private void finishPendingWrites(Session session) {
        // The worker itself enforces max attempts and its TMS client enforces backoff,
        // Retry-After, per-key rate limits and stable idempotency keys.
        // For this test-only API use short checkpoints instead of the background delay.
        for (int pass = 0; pass < 7; pass++) {
            var pending = operations.findByConversationIdOrderByCreatedAtAsc(session.conversationId())
                    .stream().filter(op -> op.getStatus() == OperationStatus.PENDING
                            || op.getStatus() == OperationStatus.RETRY_PENDING
                            || op.getStatus() == OperationStatus.IN_PROGRESS).toList();
            if (pending.isEmpty()) return;
            for (var operation : pending) {
                execution.executeForEvaluation(session.tenantId(), operation.getId());
            }
            boolean unfinished = operations.findByConversationIdOrderByCreatedAtAsc(session.conversationId())
                    .stream().anyMatch(op -> op.getStatus() == OperationStatus.PENDING
                            || op.getStatus() == OperationStatus.RETRY_PENDING
                            || op.getStatus() == OperationStatus.IN_PROGRESS);
            if (!unfinished) return;
            try {
                Thread.sleep(Math.min(1500L, 250L * (1L << Math.min(pass, 3))));
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new EvaluationUnavailableException();
            }
        }
        // Never return HTTP success claiming all work completed while a write is pending.
        throw new EvaluationUnavailableException();
    }

    private List<Map<String, String>> outboundAfter(Session session, long afterId) {
        validateSession(session);
        return messages.findByConversationIdOrderByCreatedAtAscIdAsc(session.conversationId())
                .stream()
                .filter(m -> m.getId() > afterId)
                .filter(m -> m.getSender() == MessageSender.AGENT || m.getSender() == MessageSender.HUMAN)
                .map(m -> {
                    // Secure customer-only content: decrypted only after a verified evaluator
                    // capability has been resolved to its own tenant and conversation.
                    String text = m.getEncryptedText() == null
                            ? m.getMaskedText() : encryption.decrypt(m.getEncryptedText());
                    return Map.of("text", text);
                }).toList();
    }

    private void validateSession(Session session) {
        if (conversationRepository.findByIdAndNdrEventShipmentTenantId(
                session.conversationId(), session.tenantId()).isEmpty()) {
            throw new NoSuchElementException();
        }
        if (!tenants.getTenant(session.tenantId()).isActive()) {
            throw new NoSuchElementException();
        }
    }

    private Session getOrCreateSession(String conversationId, Long tenantId) {
        String candidate = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO eval_conversation_sessions (session_id, conversation_id, tenant_id)
                VALUES (?, ?, ?)
                ON DUPLICATE KEY UPDATE session_id = session_id
                """, candidate, conversationId, tenantId);
        return jdbc.query("""
                SELECT session_id, conversation_id, tenant_id
                FROM eval_conversation_sessions
                WHERE conversation_id = ? AND tenant_id = ?
                """, (rs, n) -> new Session(rs.getString("session_id"),
                rs.getString("conversation_id"), rs.getLong("tenant_id")),
                conversationId, tenantId).stream().findFirst().orElseThrow(NoSuchElementException::new);
    }

    private Session findSession(String publicId) {
        if (publicId == null) throw new NoSuchElementException();
        try {
            if (!UUID.fromString(publicId).toString().equalsIgnoreCase(publicId)) {
                throw new NoSuchElementException();
            }
        } catch (IllegalArgumentException ex) {
            throw new NoSuchElementException();
        }
        return jdbc.query("""
                SELECT session_id, conversation_id, tenant_id
                FROM eval_conversation_sessions WHERE session_id = ?
                """, (rs, n) -> new Session(rs.getString("session_id"),
                rs.getString("conversation_id"), rs.getLong("tenant_id")),
                publicId).stream().findFirst().orElseThrow(NoSuchElementException::new);
    }

    private static EventSource pullSource() {
        // Reuse the application's existing polling event-source enum, regardless of
        // whether it was named POLL or POLLING in the initial schema.
        return Arrays.stream(EventSource.values())
                .filter(s -> s.name().contains("POLL"))
                .findFirst().orElseThrow(EvaluationUnavailableException::new);
    }

    private static Object[] locks() {
        Object[] result = new Object[64];
        Arrays.setAll(result, i -> new Object());
        return result;
    }

    private static Object stripe(Object[] locks, String value) {
        return locks[Math.floorMod(value.hashCode(), locks.length)];
    }

    public static class EvaluationUnavailableException extends RuntimeException {
        public EvaluationUnavailableException() { super("Evaluation temporarily unavailable"); }
    }
}