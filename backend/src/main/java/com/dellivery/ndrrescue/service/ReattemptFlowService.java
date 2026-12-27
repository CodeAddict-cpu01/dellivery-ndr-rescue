package com.dellivery.ndrrescue.service;

import com.dellivery.ndrrescue.agent.*;
import com.dellivery.ndrrescue.entity.*;
import com.dellivery.ndrrescue.enums.*;
import com.dellivery.ndrrescue.repository.WritebackOperationRepository;
import com.dellivery.ndrrescue.safety.EncryptionService;
import org.springframework.stereotype.Service;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Service
public class ReattemptFlowService {
    private final ConversationMemoryService memory;
    private final DeliveryDetailsService details;
    private final WritebackOperationRepository operations;
    private final EncryptionService encryption;

    public ReattemptFlowService(ConversationMemoryService memory, DeliveryDetailsService details,
                                WritebackOperationRepository operations, EncryptionService encryption) {
        this.memory = memory;
        this.details = details;
        this.operations = operations;
        this.encryption = encryption;
    }

    public String handle(Conversation c, CustomerIntent intent, String text) {
        ConversationContext context = memory.load(c);
        if (intent == CustomerIntent.REATTEMPT && context.getPendingIntent() != CustomerIntent.REATTEMPT) {
            context = new ConversationContext();
            context.setPendingIntent(CustomerIntent.REATTEMPT);
        } else if (context.getPendingIntent() != CustomerIntent.REATTEMPT) {
            return null;
        }
        if (intent == CustomerIntent.REJECTION) {
            memory.clear(c);
            c.setState(ConversationState.AWAITING_RESPONSE);
            return say(c, "Delivery proposal cancelled. Would you like to choose another date?",
                    "Delivery proposal cancel ho gaya. Koi aur date chahiye?",
                    "डिलीवरी प्रस्ताव रद्द हो गया। क्या दूसरी तारीख चुनना चाहेंगे?",
                    "டெலிவரி முன்மொழிவு ரத்து செய்யப்பட்டது. வேறு தேதியை தேர்வு செய்ய வேண்டுமா?");
        }
        if (intent == CustomerIntent.CONFIRMATION && context.isAwaitingConfirmation()
                && c.getState() == ConversationState.AWAITING_CONFIRMATION && context.hasDeliveryDetails()) {
            LocalDate date = LocalDate.parse(context.getDeliveryDate());
            if (!details.isValidDate(date)) {
                context.setDeliveryDate(null);
                context.setAwaitingConfirmation(false);
                memory.save(c, context);
                c.setState(ConversationState.COLLECTING_DETAILS);
                return unavailable(c);
            }
            String slot = context.getDeliverySlot();
            if (!slot.matches("morning|afternoon|evening")) throw new IllegalStateException("Invalid delivery slot");
            String payload = """
                    {
                        "date": "%s",
                        "slot": "%s",
                        "note": "Customer confirmed via rescue agent"
                    }
                    """.formatted(date, slot);
            WritebackOperation op = new WritebackOperation();
            op.setConversation(c);
            op.setOperationType(OperationType.REATTEMPT);
            op.setEncryptedRequestPayload(encryption.encrypt(payload));
            op.setStatus(OperationStatus.PENDING);
            op.setAttemptCount(0);
            op.setMaxAttempts(5);
            op.setNextRetryAt(LocalDateTime.now(ZoneOffset.UTC));
            operations.save(op);
            context.setAwaitingConfirmation(false);
            memory.save(c, context);
            c.setState(ConversationState.WRITEBACK_PENDING);
            c.setReminderAt(null);
            return say(c, "Thank you for confirming. Your delivery request is pending processing. It has not been scheduled yet.",
                    "Confirm karne ke liye shukriya. Request process ho rahi hai; delivery abhi schedule nahi hui.",
                    "पुष्टि के लिए धन्यवाद। अनुरोध पर काम हो रहा है; डिलीवरी अभी तय नहीं हुई है।",
                    "உறுதிப்படுத்தியதற்கு நன்றி. கோரிக்கை செயலாக்கத்தில் உள்ளது; டெலிவரி இன்னும் திட்டமிடப்படவில்லை.");
        }
        if (intent != CustomerIntent.REATTEMPT && intent != CustomerIntent.PROVIDE_DETAILS
                && intent != CustomerIntent.UNKNOWN && intent != CustomerIntent.CONFIRMATION) return null;

        LocalDate date = details.extractDate(text);
        String slot = details.extractSlot(text);
        context.setAwaitingConfirmation(false);
        if (slot != null) context.setDeliverySlot(slot);
        else if (details.mentionsSlot(text)) context.setDeliverySlot(null);
        if (date != null && !details.isValidDate(date)) {
            context.setDeliveryDate(null);
            memory.save(c, context);
            c.setState(ConversationState.COLLECTING_DETAILS);
            return unavailable(c);
        }
        if (date != null) context.setDeliveryDate(date.toString());
        else if (details.mentionsDate(text)) context.setDeliveryDate(null);

        if (context.hasDeliveryDetails()) {
            context.setAwaitingConfirmation(true);
            memory.save(c, context);
            c.setState(ConversationState.AWAITING_CONFIRMATION);
            String day = context.getDeliveryDate();
            String rawSlot = context.getDeliverySlot();
            String localSlot = CustomerInterpretation.slotLabel(c.getLanguage(), rawSlot);
            return say(c, "Please confirm delivery on " + day + ", " + rawSlot + " slot. Reply YES to confirm or NO to cancel.",
                    day + " ko " + localSlot + " delivery confirm karein. YES ya NO likhein.",
                    day + " को " + localSlot + " डिलीवरी की पुष्टि करें। हाँ या नहीं लिखें।",
                    day + " அன்று " + localSlot + " டெலிவரியை உறுதிப்படுத்துங்கள். ஆம் அல்லது இல்லை என பதிலளிக்கவும்.");
        }
        memory.save(c, context);
        c.setState(ConversationState.COLLECTING_DETAILS);
        if (context.getDeliveryDate() == null && context.getDeliverySlot() == null) {
            return say(c, "Please provide your preferred delivery date and slot: morning, afternoon or evening.",
                    "Delivery ki date aur slot bataiye: subah, dopahar ya shaam.",
                    "डिलीवरी की तारीख और समय बताएं: सुबह, दोपहर या शाम।",
                    "டெலிவரி தேதி மற்றும் நேரத்தை தெரிவிக்கவும்: காலை, மதியம் அல்லது மாலை.");
        }
        if (context.getDeliveryDate() == null) {
            return say(c, "Please provide one preferred delivery date.",
                    "Ek delivery date bataiye.", "एक डिलीवरी तारीख बताएं।", "ஒரு டெலிவரி தேதியை தெரிவிக்கவும்.");
        }
        return say(c, "Please select one delivery slot: morning, afternoon or evening.",
                "Ek slot chuniye: subah, dopahar ya shaam.",
                "एक समय चुनें: सुबह, दोपहर या शाम।", "ஒரு நேரத்தை தேர்வு செய்யுங்கள்: காலை, மதியம் அல்லது மாலை.");
    }

    private static String unavailable(Conversation c) {
        return say(c, "That date is unavailable. Please choose today or one of the next three days, excluding Sunday.",
                "Yeh date available nahi hai. Aaj ya agli teen dates mein se chuniye, Sunday ko chhodkar.",
                "यह तारीख उपलब्ध नहीं है। आज या अगले तीन दिनों में से चुनें, रविवार को छोड़कर।",
                "அந்த தேதி கிடைக்கவில்லை. இன்று அல்லது அடுத்த மூன்று நாட்களில் ஞாயிறு தவிர ஒரு தேதியை தேர்வு செய்யுங்கள்.");
    }

    private static String say(Conversation c, String en, String he, String hi, String ta) {
        return CustomerInterpretation.say(c.getLanguage(), en, he, hi, ta);
    }
}