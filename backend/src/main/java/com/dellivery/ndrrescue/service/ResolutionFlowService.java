package com.dellivery.ndrrescue.service;

import com.dellivery.ndrrescue.agent.ConversationContext;
import com.dellivery.ndrrescue.client.TmsClient;
import com.dellivery.ndrrescue.entity.*;
import com.dellivery.ndrrescue.enums.*;
import com.dellivery.ndrrescue.repository.WritebackOperationRepository;
import com.dellivery.ndrrescue.safety.EncryptionService;
import org.springframework.stereotype.Service;

import java.io.StringWriter;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.regex.*;

@Service
public class ResolutionFlowService {
    private final ConversationMemoryService memory;
    private final WritebackOperationRepository operations;
    private final EncryptionService encryption;
    private final TmsClient tms;
    private final TenantService tenants;

    private static final Pattern PIN = Pattern.compile(
            "(?<![0-9])[0-9]{5,6}(?![0-9])");
    private static final Pattern LANDMARK = Pattern.compile(
            "(?iu)(?:^|[,;])\\s*(?:near(?:by)?|landmark\\s*:?)\\s+([^,;]+)"
            + "|(?:^|[,;])\\s*([^,;]+?)\\s+(?:ke paas|के पास|அருகில்)(?=\\s*[,;]|$)");
    private static final Pattern CITY = Pattern.compile(
            "(?iu)(?:^|[,;])\\s*(?:city|शहर|நகரம்)\\s*:\\s*([^,;]+)");
    private static final Pattern ADDRESS_PREFIX = Pattern.compile(
            "(?iu)^\\s*(?:full address|correct(?:ed)? address|new address|address)"
            + "\\s*:\\s*|^\\s*(?:it is|the address is)\\s+");
    private static final Pattern ADDRESS_NUMBER = Pattern.compile(
            "(?iu)(?:\\b(?:flat|house|plot|door|block|building|apartment)\\s*(?:no\\.?\\s*)?[a-z0-9-]*[0-9]|"
            + "\\b[a-z]-[0-9]+\\b|^\\s*[0-9]+[a-z]?(?:[-/][0-9a-z]+)?\\s*[, ])");

    public ResolutionFlowService(ConversationMemoryService memory,
                                 WritebackOperationRepository operations,
                                 EncryptionService encryption,
                                 TmsClient tms, TenantService tenants) {
        this.memory = memory;
        this.operations = operations;
        this.encryption = encryption;
        this.tms = tms;
        this.tenants = tenants;
    }

    public String handle(Conversation conversation, CustomerIntent intent, String text) {
        if (intent == CustomerIntent.HUMAN_REQUEST || intent == CustomerIntent.ABUSE
                || intent == CustomerIntent.REFUND_REQUEST
                || intent == CustomerIntent.DISCOUNT_REQUEST
                || intent == CustomerIntent.OPT_OUT || intent == CustomerIntent.REATTEMPT) {
            return null;
        }
        ConversationContext context = memory.load(conversation);
        CustomerIntent pending = context.getPendingIntent();
        if (isResolution(intent) && intent != pending) {
            context = new ConversationContext();
            context.setPendingIntent(intent);
            pending = intent;
        }
        if (!isResolution(pending)) return null;
        if (intent == CustomerIntent.REJECTION) {
            memory.clear(conversation);
            conversation.setState(ConversationState.AWAITING_RESPONSE);
            return say(conversation, "Request cancelled. No changes were made.",
                    "Request cancel ho gayi. Koi change nahi hua.",
                    "अनुरोध रद्द कर दिया गया। कोई बदलाव नहीं हुआ।",
                    "கோரிக்கை ரத்து செய்யப்பட்டது. மாற்றம் எதுவும் செய்யப்படவில்லை.");
        }
        if (intent == CustomerIntent.CONFIRMATION
                && context.isAwaitingConfirmation()
                && conversation.getState() == ConversationState.AWAITING_CONFIRMATION) {
            if (pending == CustomerIntent.ADDRESS_UPDATE) {
                if (!complete(context)) return askAddress(conversation, context);
                if (!serviceable(conversation, context.getPincode())) {
                    context.setPincode(null);
                    return askAddress(conversation, context);
                }
                Properties payload = new Properties();
                payload.setProperty("line1", context.getAddressLine1());
                payload.setProperty("landmark", context.getLandmark());
                payload.setProperty("city", context.getCity());
                payload.setProperty("pincode", context.getPincode());
                enqueue(conversation, OperationType.ADDRESS_UPDATE, payload);
            } else if (pending == CustomerIntent.PREPAID) {
                enqueue(conversation, OperationType.PREPAID_CONVERSION, new Properties());
            } else {
                Properties payload = new Properties();
                payload.setProperty("reason", "Customer confirmed return");
                enqueue(conversation, OperationType.RTO_CONFIRMATION, payload);
            }
            context.setAwaitingConfirmation(false);
            memory.save(conversation, context);
            conversation.setState(ConversationState.WRITEBACK_PENDING);
            conversation.setReminderAt(null);
            return say(conversation, "Thank you. Your confirmed request is being processed; it is not completed yet.",
                    "Shukriya. Aapki request process ho rahi hai; abhi complete nahi hui.",
                    "धन्यवाद। आपके अनुरोध पर काम हो रहा है; यह अभी पूरा नहीं हुआ है।",
                    "நன்றி. உங்கள் கோரிக்கை செயலாக்கத்தில் உள்ளது; இன்னும் நிறைவடையவில்லை.");
        }

        if (pending == CustomerIntent.ADDRESS_UPDATE) {
            collectAddress(context, text);
            String pin = context.getPincode();
            if (pin != null && (!pin.matches("[1-9][0-9]{5}") || !serviceable(conversation, pin))) {
                context.setPincode(null);
                context.setAwaitingConfirmation(false);
                memory.save(conversation, context);
                conversation.setState(ConversationState.COLLECTING_DETAILS);
                return say(conversation, "That pincode is invalid or could not be verified. Please send a valid, serviceable six-digit pincode.",
                        "Yeh pincode valid ya verified nahi hai. Sahi six-digit pincode bhejiye.",
                        "यह पिनकोड अमान्य है या सत्यापित नहीं हो सका। सही छह अंकों का पिनकोड भेजें।",
                        "இந்த பின்கோடு தவறானது அல்லது சரிபார்க்க முடியவில்லை. சரியான ஆறு இலக்க பின்கோடை அனுப்புங்கள்.");
            }
            if (pin != null && blank(context.getCity())) {
                context.setCity(originalCity(conversation));
            }
            if (!complete(context)) return askAddress(conversation, context);
            context.setAwaitingConfirmation(true);
            memory.save(conversation, context);
            conversation.setState(ConversationState.AWAITING_CONFIRMATION);
            // Do not put raw address or landmark in the ordinary masked transcript.
            String suffix = " " + context.getPincode() + ". ";
            return say(conversation,
                    "Please confirm the corrected house/street, landmark and city you supplied, with pincode" + suffix + "Reply YES to confirm or NO to cancel.",
                    "Aapke diye hue naye address, landmark aur city ko confirm karein, pincode" + suffix + "YES ya NO likhein.",
                    "कृपया दिए गए नए पते, लैंडमार्क और शहर की पुष्टि करें। पिनकोड" + suffix + "हाँ या नहीं लिखें।",
                    "திருத்திய முகவரி, அடையாள இடம் மற்றும் நகரத்தை உறுதிப்படுத்துங்கள். பின்கோடு" + suffix + "ஆம் அல்லது இல்லை என பதிலளிக்கவும்.");
        }

        context.setAwaitingConfirmation(true);
        memory.save(conversation, context);
        conversation.setState(ConversationState.AWAITING_CONFIRMATION);
        if (pending == CustomerIntent.PREPAID) {
            return say(conversation, "Would you like us to request an official prepaid payment link? Reply YES to confirm or NO to cancel. Never share your OTP, PIN or card details.",
                    "Official prepaid payment link mangwana hai? YES ya NO likhein. OTP, PIN ya card details share na karein.",
                    "क्या आधिकारिक प्रीपेड भुगतान लिंक चाहिए? हाँ या नहीं लिखें। OTP, PIN या कार्ड विवरण साझा न करें।",
                    "அதிகாரப்பூர்வ முன்பண இணைப்பு வேண்டுமா? ஆம் அல்லது இல்லை என பதிலளிக்கவும். OTP, PIN அல்லது அட்டை விவரங்களை பகிர வேண்டாம்.");
        }
        return say(conversation, "Please confirm: should we return this parcel to the sender with no further delivery attempt? Reply YES to confirm or NO to cancel.",
                "Confirm karein: parcel sender ko wapas bhejna hai, dobara delivery nahi hogi? YES ya NO likhein.",
                "पुष्टि करें: क्या पार्सल वापस भेज दें और दोबारा डिलीवरी न करें? हाँ या नहीं लिखें।",
                "பார்சலை அனுப்புநரிடம் திருப்பி அனுப்பி, மீண்டும் டெலிவரி செய்ய வேண்டாமா? ஆம் அல்லது இல்லை என பதிலளிக்கவும்.");
    }

    // Called within the existing locked customer-message transaction.
    public void queueOptOut(Conversation conversation) {
        for (WritebackOperation operation : operations.findByConversationIdOrderByCreatedAtAsc(conversation.getId())) {
            if (operation.getOperationType() == OperationType.OPT_OUT
                    && operation.getStatus() != OperationStatus.FAILED
                    && operation.getStatus() != OperationStatus.CANCELLED) return;
            if (operation.getStatus() == OperationStatus.PENDING
                    || operation.getStatus() == OperationStatus.RETRY_PENDING) {
                operation.setStatus(OperationStatus.CANCELLED);
                operation.setCompletedAt(LocalDateTime.now(ZoneOffset.UTC));
                operations.save(operation);
            }
        }
        enqueue(conversation, OperationType.OPT_OUT, new Properties());
    }

    private void enqueue(Conversation conversation, OperationType type, Properties payload) {
        try {
            StringWriter writer = new StringWriter();
            payload.store(writer, null);
            WritebackOperation operation = new WritebackOperation();
            operation.setConversation(conversation);
            operation.setOperationType(type);
            operation.setEncryptedRequestPayload(encryption.encrypt(writer.toString()));
            operation.setStatus(OperationStatus.PENDING);
            operation.setAttemptCount(0);
            operation.setMaxAttempts(5);
            operation.setNextRetryAt(LocalDateTime.now(ZoneOffset.UTC));
            operations.save(operation);
        } catch (Exception ex) {
            throw new IllegalStateException("Could not queue resolution");
        }
    }

    private String askAddress(Conversation c, ConversationContext context) {
        context.setAwaitingConfirmation(false);
        memory.save(c, context);
        c.setState(ConversationState.COLLECTING_DETAILS);
        return say(c, "Please send the missing corrected address details: house/flat number, street, landmark, city and six-digit pincode. Previously supplied details are retained.",
                "Missing address details bhejiye: house/flat number, street, landmark, city aur six-digit pincode.",
                "कृपया शेष विवरण भेजें: मकान/फ्लैट नंबर, सड़क, लैंडमार्क, शहर और छह अंकों का पिनकोड।",
                "வீடு/குடியிருப்பு எண், தெரு, அடையாள இடம், நகரம் மற்றும் ஆறு இலக்க பின்கோடு ஆகியவற்றில் விடுபட்ட விவரங்களை அனுப்புங்கள்.");
    }

    private void collectAddress(ConversationContext context, String text) {
        // Retain already collected fields when the customer corrects only the PIN.
        Matcher pins = PIN.matcher(text);
        if (pins.find()) context.setPincode(pins.group());
        String candidate = text.strip();
        Matcher city = CITY.matcher(candidate);
        if (city.find()) {
            context.setCity(city.group(1).strip());
            candidate = city.replaceFirst("");
        }
        // Remove introductory sentence before a supplied address.
        int sentenceEnd = Math.max(candidate.indexOf(". "), candidate.indexOf("।"));
        if (sentenceEnd >= 0 && sentenceEnd < 100) {
            String rest = candidate.substring(sentenceEnd + 1).strip();
            if (ADDRESS_NUMBER.matcher(rest).find()) candidate = rest;
        }
        candidate = ADDRESS_PREFIX.matcher(candidate).replaceFirst("").strip();
        candidate = candidate.replaceFirst(
                "(?iu)[,;]?\\s*(?:pin\\s*code|pin|पिनकोड|பின்கோடு)?\\s*(?<![0-9])[0-9]{5,6}(?![0-9])\\s*[.!?]?\\s*$", "");
        Matcher landmark = LANDMARK.matcher(candidate);
        if (landmark.find()) {
            context.setLandmark((landmark.group(1) != null ? landmark.group(1)
                    : landmark.group(2)).strip());
            candidate = candidate.substring(0, landmark.start()).strip();
        }
        candidate = candidate.replaceAll("^[,;\\s]+|[,;\\s]+$", "").strip();
        if (ADDRESS_NUMBER.matcher(candidate).find() && candidate.length() >= 8) {
            context.setAddressLine1(candidate);
        }
    }

    private boolean serviceable(Conversation conversation, String pin) {
        try {
            Shipment shipment = conversation.getNdrEvent().getShipment();
            Map<String, Object> result = tms.checkPincode(tenants.getApiKey(shipment.getTenant()), pin);
            return Boolean.TRUE.equals(result.get("valid"))
                    && Boolean.TRUE.equals(result.get("serviceable"));
        } catch (RuntimeException ex) {
            // Fail closed. Do not leak PII, API keys or remote bodies.
            return false;
        }
    }

    private String originalCity(Conversation conversation) {
        try {
            Shipment shipment = conversation.getNdrEvent().getShipment();
            Map<String, Object> result = tms.getShipment(tenants.getApiKey(shipment.getTenant()), shipment.getAwb());
            if (result.get("address") instanceof Map<?, ?> address
                    && address.get("city") instanceof String city) return city;
        } catch (RuntimeException ex) {
            // Ask for city rather than guessing.
        }
        return null;
    }

    private boolean complete(ConversationContext c) {
        return !blank(c.getAddressLine1()) && !blank(c.getLandmark())
                && !blank(c.getCity()) && !blank(c.getPincode());
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static boolean isResolution(CustomerIntent intent) {
        return intent == CustomerIntent.ADDRESS_UPDATE
                || intent == CustomerIntent.PREPAID || intent == CustomerIntent.REFUSAL;
    }

    private static String say(Conversation c, String en, String hinglish, String hi, String ta) {
        return switch (String.valueOf(c.getLanguage()).toLowerCase(Locale.ROOT)) {
            case "hinglish", "hi-en" -> hinglish;
            case "hi" -> hi;
            case "ta" -> ta;
            default -> en;
        };
    }
}