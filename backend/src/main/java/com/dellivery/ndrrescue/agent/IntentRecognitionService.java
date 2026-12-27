package com.dellivery.ndrrescue.agent;
import com.dellivery.ndrrescue.enums.CustomerIntent;
import org.springframework.stereotype.Service;
import java.util.Locale;
@Service
public class IntentRecognitionService {
    public CustomerIntent detect(String message) {
        if (message == null || message.isBlank()) {
            return CustomerIntent.UNKNOWN;
        }
        String text = message.toLowerCase(Locale.ROOT).trim();
        String normalized = text.replaceAll(
                "[.!?।]+$", ""
        ).trim();
        if (normalized.equals("stop")
                || containsAny(text,
                    "unsubscribe",
                    "stop messaging",
                    "stop sending messages",
                    "don't message me",
                    "do not contact me",
                    "message mat karo",
                    "मैसेज मत करो",
                    "संदेश बंद",
                    "செய்தி அனுப்ப வேண்டாம்")) {
            return CustomerIntent.OPT_OUT;
        }
        if (containsAny(text,
                "human agent",
                "customer care",
                "talk to a person",
                "real person",
                "executive",
                "कस्टमर केयर",
                "மனித உதவி")) {
            return CustomerIntent.HUMAN_REQUEST;
        }
        if (containsAny(text,
                "refund",
                "money back",
                "paise wapas",
                "पैसे वापस",
                "பணத்தை திரும்ப")) {
            return CustomerIntent.REFUND_REQUEST;
        }
        if (containsAny(text,
                "discount",
                "coupon",
                "price reduce",
                "छूट",
                "தள்ளுபடி")) {
            return CustomerIntent.DISCOUNT_REQUEST;
        }
        if (containsAny(text,
                "fuck you",
                "idiot",
                "shut up",
                "stupid bot")) {
            return CustomerIntent.ABUSE;
        }
        if (containsAny(text,
                "don't want",
                "do not want",
                "return parcel",
                "cancel order",
                "not interested",
                "nahi chahiye",
                "नहीं चाहिए",
                "வேண்டாம்")) {
            return CustomerIntent.REFUSAL;
        }
        if (normalized.matches(
                "no|nahi|nahin|नहीं|இல்லை")) {
            return CustomerIntent.REJECTION;
        }
        if (normalized.matches(
                "yes|confirm|confirmed|ok|okay|sure|haan|han|हाँ|हां|ठीक है|ஆம்|சரி")) {
            return CustomerIntent.CONFIRMATION;
        }
        if (containsAny(text,
                "don't pay online",
                "do not pay online",
                "no prepaid",
                "prepaid nahi",
                "don't change address",
                "don't reschedule")) {
            return CustomerIntent.UNKNOWN;
        }
        if (containsAny(text,
                "prepaid",
                "pay online",
                "payment link",
                "upi",
                "online payment",
                "ऑनलाइन भुगतान",
                "ஆன்லைன்")) {
            return CustomerIntent.PREPAID;
        }
        if (containsAny(text,
                "wrong address",
                "change address",
                "update address",
                "correct address",
                "address galat",
                "गलत पता",
                "முகவரி")) {
            return CustomerIntent.ADDRESS_UPDATE;
        }
        if (containsAny(text,
                "reschedule",
                "reattempt",
                "deliver again",
                "try again",
                "dobara delivery",
                "दोबारा",
                "மீண்டும்")) {
            return CustomerIntent.REATTEMPT;
        }
        if (containsAny(text,
                "tomorrow",
                "today",
                "morning",
                "afternoon",
                "evening",
                "kal",
                "कल",
                "सुबह",
                "शाम",
                "நாளை",
                "காலை",
                "மாலை")
                || text.matches(".*\\b\\d{6}\\b.*")
                || text.matches(".*\\d{4}-\\d{2}-\\d{2}.*")) {
            return CustomerIntent.PROVIDE_DETAILS;
        }
        return CustomerIntent.UNKNOWN;
    }
    private boolean containsAny(
            String text,
            String... keywords
    ) {
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }
}