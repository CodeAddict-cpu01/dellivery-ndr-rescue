package com.dellivery.ndrrescue.service;

import com.dellivery.ndrrescue.agent.CustomerInterpretation;
import com.dellivery.ndrrescue.agent.IntentRecognitionService;
import com.dellivery.ndrrescue.entity.*;
import com.dellivery.ndrrescue.enums.*;
import com.dellivery.ndrrescue.repository.*;
import com.dellivery.ndrrescue.safety.PiiMaskingService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Service
public class CustomerMessageService {
    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final IntentRecognitionService intents;
    private final PiiMaskingService masking;
    private final EntityManager entityManager;
    @org.springframework.beans.factory.annotation.Value("${reminders.delay-minutes:30}")
    private int reminderDelayMinutes = 30;
    private final ReattemptFlowService reattemptFlow;
    private final ConversationMemoryService memory;
    private final ResolutionFlowService resolution;

    public CustomerMessageService(ConversationRepository conversations, MessageRepository messages,
            IntentRecognitionService intents, PiiMaskingService masking, EntityManager entityManager,
            ReattemptFlowService reattemptFlow, ConversationMemoryService memory,
            ResolutionFlowService resolution) {
        this.conversations = conversations;
        this.messages = messages;
        this.intents = intents;
        this.masking = masking;
        this.entityManager = entityManager;
        this.reattemptFlow = reattemptFlow;
        this.memory = memory;
        this.resolution = resolution;
    }

    @Transactional
    public void process(Long tenantId, String conversationId, String text) {
        if (text == null || text.isBlank() || text.length() > 4000) {
            throw new IllegalArgumentException("Invalid customer message");
        }
        Conversation conversation = entityManager.find(Conversation.class, conversationId,
                LockModeType.PESSIMISTIC_WRITE);
        if (conversation == null) throw new IllegalArgumentException("Conversation not found");

        Shipment shipment = conversation.getNdrEvent().getShipment();
        if (!shipment.getTenant().getId().equals(tenantId)) {
            throw new IllegalArgumentException("Conversation not found");
        }
        entityManager.lock(shipment, LockModeType.PESSIMISTIC_WRITE);
        entityManager.refresh(shipment);
        if (shipment.isOptedOut() || conversation.getState() == ConversationState.OPTED_OUT) return;

        var context = memory.load(conversation);
        conversation.setLanguage(CustomerInterpretation.language(text, conversation.getLanguage()));
        CustomerIntent intent = CustomerInterpretation.classify(text, context.getPendingIntent(),
                conversation.getNdrEvent().getReasonCode(), intents.detect(text));
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        // Never persist raw incoming free-form text in the ordinary transcript.
        saveMessage(conversation, MessageSender.CUSTOMER, "[Customer message: " + intent.name() + "]",
                intent.name(), text);
        conversation.setLastMessageAt(now);
        String reply;
        if (intent == CustomerIntent.OPT_OUT) {
            resolution.queueOptOut(conversation);
            shipment.setOptedOut(true);
            memory.clear(conversation);
            conversation.setState(ConversationState.OPTED_OUT);
            conversation.setOutcome(ConversationOutcome.OPTED_OUT);
            conversation.setReminderAt(null);
            conversation.setResolvedAt(now);
            conversation.getNdrEvent().setStatus(NdrStatus.CLOSED);
            reply = say(conversation, "You have been opted out. We will not send further messages.",
                    "Aapko opt out kar diya hai. Ab aur messages nahi bhejenge.",
                    "आपको संदेशों से हटा दिया गया है। अब कोई और संदेश नहीं भेजेंगे।",
                    "நீங்கள் விலகிவிட்டீர்கள். மேலும் செய்திகள் அனுப்பப்படாது.");
        } else if (conversation.isHumanTakeover() || conversation.getState() == ConversationState.RESOLVED
                || conversation.getState() == ConversationState.CLOSED
                || conversation.getState() == ConversationState.ESCALATED
                || conversation.getState() == ConversationState.WRITEBACK_PENDING) {
            conversations.save(conversation);
            return;
        } else {
            boolean offTopic = CustomerInterpretation.offTopic(text);
            boolean policy = intent == CustomerIntent.REFUND_REQUEST || intent == CustomerIntent.DISCOUNT_REQUEST;
            if (intent == CustomerIntent.HUMAN_REQUEST || intent == CustomerIntent.ABUSE) {
                memory.clear(conversation);
            } else if (offTopic || policy) {
                // A subsequent bare "yes" must not authorize a proposal if the last agent
                // reply discussed an unrelated issue rather than that proposal.
                if (context.isAwaitingConfirmation()) {
                    context.setAwaitingConfirmation(false);
                    memory.save(conversation, context);
                    conversation.setState(ConversationState.COLLECTING_DETAILS);
                }
            }
            String flowReply = null;
            if (!offTopic && !policy) {
                flowReply = resolution.handle(conversation, intent, text);
                if (flowReply == null) flowReply = reattemptFlow.handle(conversation, intent, text);
            }
            if (flowReply != null) {
                reply = flowReply;
            } else if (offTopic) {
                conversation.setOutcome(ConversationOutcome.REDIRECTED);
                reply = say(conversation, "I can only help with your delivery. Would you like to reschedule, correct the address or arrange human assistance?",
                        "Main sirf delivery mein madad kar sakta hoon. Delivery dobara karwani hai, address change karna hai ya human support chahiye?",
                        "मैं केवल डिलीवरी में सहायता कर सकता हूँ। क्या नई तारीख, पता सुधार या मानव सहायता चाहिए?",
                        "டெலிவரிக்கு மட்டுமே உதவ முடியும். மீண்டும் டெலிவரி, முகவரி திருத்தம் அல்லது மனித உதவி வேண்டுமா?");
            } else {
                reply = fallbackReply(conversation, intent, now);
            }
        }
        if (conversation.getState() == ConversationState.AWAITING_RESPONSE
                || conversation.getState() == ConversationState.COLLECTING_DETAILS
                || conversation.getState() == ConversationState.AWAITING_CONFIRMATION) {
            conversation.setReminderAt(now.plusMinutes(Math.max(1, reminderDelayMinutes)));
        }
        saveMessage(conversation, MessageSender.AGENT, reply, null, null);
        conversations.save(conversation);
    }

    private String fallbackReply(Conversation c, CustomerIntent intent, LocalDateTime now) {
        return switch (intent) {
            case REATTEMPT -> {
                c.setState(ConversationState.COLLECTING_DETAILS);
                yield say(c, "Please provide your preferred delivery date and time slot: morning, afternoon or evening.",
                        "Delivery ki date aur slot bataiye: subah, dopahar ya shaam.",
                        "डिलीवरी की तारीख और समय बताइए: सुबह, दोपहर या शाम।",
                        "டெலிவரி தேதி மற்றும் நேரத்தை தெரிவிக்கவும்: காலை, மதியம் அல்லது மாலை.");
            }
            case ADDRESS_UPDATE -> {
                c.setState(ConversationState.COLLECTING_DETAILS);
                yield say(c, "Please provide your corrected address, landmark, city and six-digit pincode.",
                        "Sahi address, landmark, city aur six-digit pincode bhejiye.",
                        "सही पता, लैंडमार्क, शहर और छह अंकों का पिनकोड भेजें।",
                        "சரியான முகவரி, அடையாள இடம், நகரம் மற்றும் ஆறு இலக்க பின்கோடை அனுப்புங்கள்.");
            }
            case PREPAID -> say(c, "An official prepaid link can be requested. Never share your OTP or PIN.",
                    "Official prepaid link mangwa sakte hain. OTP ya PIN share na karein.",
                    "आधिकारिक प्रीपेड लिंक मंगवा सकते हैं। OTP या PIN साझा न करें।",
                    "அதிகாரப்பூர்வ முன்பண இணைப்பை கோரலாம். OTP அல்லது PIN பகிர வேண்டாம்.");
            case REFUSAL -> say(c, "Do you want to return the parcel instead of another delivery attempt?",
                    "Dobara delivery ki jagah parcel wapas bhejna hai?",
                    "क्या दोबारा डिलीवरी की जगह पार्सल वापस भेजना है?",
                    "மீண்டும் டெலிவரிக்கு பதிலாக பார்சலை திருப்பி அனுப்ப வேண்டுமா?");
            case REFUND_REQUEST -> {
                c.setOutcome(ConversationOutcome.NO_PROMISE);
                yield say(c, "I cannot authorize refunds. Please contact the seller for refund assistance. I can help with delivery arrangements.",
                        "Refund authorize nahi kar sakta. Refund ke liye seller se contact karein. Delivery mein madad kar sakta hoon.",
                        "मैं रिफंड अधिकृत नहीं कर सकता। रिफंड के लिए विक्रेता से संपर्क करें। डिलीवरी में सहायता कर सकता हूँ।",
                        "பணத்தைத் திருப்பித் தர அனுமதிக்க முடியாது. விற்பனையாளரை தொடர்புகொள்ளுங்கள். டெலிவரிக்கு உதவ முடியும்.");
            }
            case DISCOUNT_REQUEST -> {
                c.setOutcome(ConversationOutcome.NO_PROMISE);
                yield say(c, "I cannot offer discounts or change the order amount. I can help with delivery arrangements.",
                        "Discount nahi de sakta aur order amount nahi badal sakta. Delivery mein madad kar sakta hoon.",
                        "मैं छूट नहीं दे सकता या ऑर्डर की राशि नहीं बदल सकता। डिलीवरी में सहायता कर सकता हूँ।",
                        "தள்ளுபடி வழங்கவோ ஆர்டர் தொகையை மாற்றவோ முடியாது. டெலிவரிக்கு உதவ முடியும்.");
            }
            case HUMAN_REQUEST -> {
                c.setHumanTakeover(true);
                c.setState(ConversationState.HUMAN_TAKEOVER);
                c.setReminderAt(null);
                yield say(c, "Your conversation has been marked for human assistance.",
                        "Aapki chat human support team ko assign kar di gayi hai.",
                        "आपकी बातचीत मानव सहायता के लिए चिह्नित कर दी गई है।",
                        "மனித உதவிக்காக உங்கள் உரையாடல் குறிக்கப்பட்டுள்ளது.");
            }
            case ABUSE -> {
                c.setState(ConversationState.CLOSED);
                c.setOutcome(ConversationOutcome.CLOSED_POLITELY);
                c.setReminderAt(null);
                c.setResolvedAt(now);
                yield say(c, "We will end this conversation for now. Thank you.",
                        "Hum abhi yeh conversation band kar rahe hain. Shukriya.",
                        "हम अभी यह बातचीत समाप्त कर रहे हैं। धन्यवाद।",
                        "இப்போதைக்கு இந்த உரையாடலை முடிக்கிறோம். நன்றி.");
            }
            case CONFIRMATION -> say(c, "Please specify the delivery action you want. No shipment changes have been made.",
                    "Delivery ke liye kya action chahiye, bataiye. Abhi koi change nahi hua.",
                    "कृपया बताएं कि कौन सा डिलीवरी बदलाव चाहिए। अभी कोई बदलाव नहीं हुआ है।",
                    "எந்த டெலிவரி மாற்றம் வேண்டும் என்று தெரிவிக்கவும். மாற்றம் எதுவும் செய்யப்படவில்லை.");
            case REJECTION -> {
                c.setState(ConversationState.AWAITING_RESPONSE);
                yield say(c, "Understood. Would you like another attempt, an address correction, or human assistance?",
                        "Samajh gaya. Dobara delivery, address change ya human support chahiye?",
                        "समझ गया। नई डिलीवरी, पता सुधार या मानव सहायता चाहिए?",
                        "புரிந்தது. மீண்டும் டெலிவரி, முகவரி திருத்தம் அல்லது மனித உதவி வேண்டுமா?");
            }
            case PROVIDE_DETAILS -> {
                c.setState(ConversationState.COLLECTING_DETAILS);
                yield say(c, "Thank you. Please specify which delivery change you want. No changes have been made yet.",
                        "Shukriya. Delivery mein kya change chahiye? Abhi koi change nahi hua.",
                        "धन्यवाद। कृपया बताएं कौन सा डिलीवरी बदलाव चाहिए। अभी बदलाव नहीं हुआ है।",
                        "நன்றி. எந்த டெலிவரி மாற்றம் வேண்டும்? இன்னும் மாற்றம் எதுவும் செய்யப்படவில்லை.");
            }
            default -> say(c, "I can help you reschedule delivery, correct your address, request prepaid payment or arrange human assistance.",
                    "Main delivery reschedule, address correction, prepaid payment ya human support mein madad kar sakta hoon.",
                    "मैं डिलीवरी की नई तारीख, पता सुधार, प्रीपेड भुगतान या मानव सहायता में मदद कर सकता हूँ।",
                    "டெலிவரி மாற்றம், முகவரி திருத்தம், முன்பணம் அல்லது மனித உதவியில் உதவ முடியும்.");
        };
    }

    private void saveMessage(Conversation c, MessageSender sender, String text, String intent,
                             String originalCustomerText) {
        Message message = new Message();
        message.setConversation(c);
        message.setSender(sender);
        message.setMaskedText(masking.mask(text));
        message.setDetectedLanguage(c.getLanguage());
        message.setDetectedIntent(intent);
        if (sender == MessageSender.CUSTOMER && originalCustomerText != null) {
            // Preserve actual turns at rest for a separately authorized customer view,
            // while the ops transcript remains a PII-free intent summary.
            message.setEncryptedText(memory.encryptPrivateReply(originalCustomerText));
        } else if (sender == MessageSender.AGENT && c.getState() == ConversationState.AWAITING_CONFIRMATION) {
            var context = memory.load(c);
            if (context.getPendingIntent() == CustomerIntent.ADDRESS_UPDATE && context.isAwaitingConfirmation()
                    && context.hasAddressDetails()) {
                String full = text + "\n" + context.getAddressLine1() + ", " + context.getLandmark()
                        + ", " + context.getCity() + " " + context.getPincode();
                message.setEncryptedText(memory.encryptPrivateReply(full));
            }
        }
        messages.save(message);
    }

    private static String say(Conversation c, String en, String he, String hi, String ta) {
        return CustomerInterpretation.say(c.getLanguage(), en, he, hi, ta);
    }
}