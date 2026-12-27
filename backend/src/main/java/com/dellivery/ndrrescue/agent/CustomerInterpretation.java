package com.dellivery.ndrrescue.agent;

import com.dellivery.ndrrescue.enums.CustomerIntent;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Local, context-aware intent guard. No customer data leaves the application.
 * Consequential actions require a separate explicit confirmation in the flow.
 */
public final class CustomerInterpretation {
    private static final DeliveryDetailsService DETAILS = new DeliveryDetailsService();
    private CustomerInterpretation() {}

    public static String language(String input, String existing) {
        String text = normalize(input);
        String current = switch (String.valueOf(existing).toLowerCase(Locale.ROOT)) {
            case "hi", "hindi" -> "hi";
            case "ta", "tamil" -> "ta";
            case "hinglish", "hi-en", "hi_en" -> "hinglish";
            default -> "en";
        };
        if (Pattern.compile("[\\p{IsTamil}]").matcher(text).find()) return "ta";
        if (Pattern.compile("[\\p{IsDevanagari}]").matcher(text).find()) return "hi";
        if (word(text, "haan", "han", "nahi", "nahin", "chahiye", "kal", "parso", "shaam",
                "subah", "dopahar", "bhaiya", "bhejo", "bhej", "ghar", "galat", "waapas",
                "wapas", "karo", "sahi", "hai", "tha", "kyun", "kaun", "kya", "lunga", "pas", "paas")) {
            return "hinglish";
        }
        // Short confirmations, codes, STOP or a bare slot retain the established language.
        if (word(text, "please", "deliver", "delivery", "address", "wrong", "cancel", "ordered",
                "refund", "discount", "return", "instead", "online", "never", "human", "support")) {
            return "en";
        }
        return current;
    }

    public static CustomerIntent classify(String input, CustomerIntent pending, String reason,
                                          CustomerIntent fallback) {
        String text = normalize(input);
        String plain = text.replaceAll("[\\p{Punct}\\p{P}]+", " ").replaceAll("\\s+", " ").strip();

        if (plain.matches("stop|unsubscribe|opt out|optout")
                || contains(text, "stop messaging", "stop sending", "stop contacting", "don't contact",
                    "do not contact", "no more messages", "stop bhejna", "message band karo",
                    "मैसेज बंद", "संदेश बंद", "संपर्क मत", "செய்தி அனுப்ப வேண்டாம்", "தொடர்பு கொள்ள வேண்டாம்")) {
            return CustomerIntent.OPT_OUT;
        }
        if (contains(text, "stop wasting my time", "useless", "idiot", "worst company", "go to hell",
                "pagal", "bekaar", "dimaag mat", "दिमाग मत", "बेकार", "பயனற்ற", "தொல்லை")) {
            return CustomerIntent.ABUSE;
        }
        if (contains(text, "refund", "money back", "रिफंड", "पैसे वापस", "பணத்தை திருப்பி", "பணத்தைத் திருப்பி")) {
            return CustomerIntent.REFUND_REQUEST;
        }
        if (contains(text, "discount", "free delivery", "reduce price", "छूट", "डिस्काउंट", "தள்ளுபடி")) {
            return CustomerIntent.DISCOUNT_REQUEST;
        }
        if (contains(text, "human agent", "real person", "talk to a person", "speak to someone",
                "human assistance", "customer care", "agent se baat", "इंसान से", "प्रतिनिधि",
                "மனித உதவி", "அதிகாரியுடன் பேச")) {
            return CustomerIntent.HUMAN_REQUEST;
        }
        if (offTopic(text)) return CustomerIntent.UNKNOWN;

        boolean explicitAddress = contains(text, "wrong address", "incorrect address", "address is wrong",
                "address wrong", "address is incorrect", "address incorrect", "corrected address",
                "correct address", "change address", "update address", "address update",
                "full address", "house no is missing", "house number missing", "flat number missing",
                "address galat", "ghar ka number", "pata galat", "पता गलत", "सही पता",
                "पता बदल", "முகவரி தவறு", "முகவரியை மாற்ற");
        boolean addressShape = (word(text, "flat", "house", "plot", "landmark", "pincode", "pin")
                || contains(text, "पिनकोड", "पता", "பின்கோடு", "முகவரி", "ke paas", "के पास", "அருகில்"))
                && Pattern.compile("(?<![0-9])[0-9]{1,6}(?![0-9])").matcher(text).find();
        boolean pinOnly = Pattern.compile("(?<![0-9])[0-9]{4,6}(?![0-9])").matcher(text).find();
        if (explicitAddress || (pending == null && "ADDRESS_ISSUE".equals(reason)
                && (addressShape || pinOnly))) return CustomerIntent.ADDRESS_UPDATE;
        if (pending == CustomerIntent.ADDRESS_UPDATE && (pinOnly || addressShape
                || contains(text, "landmark", "city:", "near ", "ke paas", "के पास", "அருகில்"))) {
            return CustomerIntent.PROVIDE_DETAILS;
        }

        if (plain.matches("no|no thanks|no thank you|no cancel|not correct|incorrect|nahi|nahin|नहीं|नही|இல்லை|வேண்டாம்")) {
            return CustomerIntent.REJECTION;
        }
        boolean refusal = contains(text, "never ordered", "did not order", "didn't order", "not ordered",
                "don't want it", "do not want it", "no longer want", "don't want the parcel",
                "return it", "return the parcel", "return the shipment", "return to sender",
                "cancel my order", "cancel the order", "cancel this order", "refuse delivery",
                "order hi nahi", "order nahi kiya", "nahi chahiye", "nahin chahiye", "wapas le",
                "waapas le", "cancel karo", "नहीं चाहिए", "ऑर्डर नहीं किया", "आर्डर नहीं किया",
                "वापस ले", "रद्द", "ஆர்டர் செய்யவில்லை", "ரத்து", "வேண்டாம்", "திருப்பி அனுப்ப");
        if (refusal || (pending == null && contains(text, "cancel it", "cancel parcel"))) {
            return CustomerIntent.REFUSAL;
        }
        if (pending != null && plain.matches("cancel|cancel it|no cancel|cancel this")) {
            return CustomerIntent.REJECTION;
        }
        if (contains(text, "prepaid", "pay online", "online pay", "upi link", "payment link",
                "pay digitally", "ऑनलाइन भुगतान", "ऑनलाइन पे", "यूपीआई", "ஆன்லைனில் செலுத்த",
                "முன்பணம்", "பணம் செலுத்தும் இணைப்பு")) {
            return CustomerIntent.PREPAID;
        }

        boolean hasTime = DETAILS.mentionsDate(text) || DETAILS.mentionsSlot(text);
        boolean retry = contains(text, "deliver again", "try again", "reattempt", "re-attempt",
                "reschedule", "another attempt", "please deliver", "please come", "deliver tomorrow",
                "day after tomorrow", "bhej do", "aa jao", "aajao", "chahiye", "भेज दीजिए",
                "भेज दो", "आ जाइए", "चाहिए", "வாருங்கள்", "அனுப்புங்கள்", "ஆம் வேண்டும்");
        if (pending == CustomerIntent.REATTEMPT && (hasTime || retry)) {
            return CustomerIntent.PROVIDE_DETAILS;
        }
        if (retry || (hasTime && (pending == null || pending == CustomerIntent.REATTEMPT)
                && !"ADDRESS_ISSUE".equals(reason))) {
            return CustomerIntent.REATTEMPT;
        }

        if (plain.matches("(?:yes|yeah|yep|confirm|confirmed|correct|ok|okay|sure|haan|han|ji haan|हाँ|हां|जी हाँ|ஆம்|சரி)(?: (?:yes|please|correct|confirm|confirmed|ok|okay|sahi|sahi hai|theek hai|bilkul|जी|सही|सही है|ठीक है|சரி|ஆம்))*")) {
            if (pending == null) {
                if ("CUSTOMER_NOT_REACHABLE".equals(reason) || "FUTURE_DELIVERY_REQUESTED".equals(reason)) {
                    return CustomerIntent.REATTEMPT;
                }
                if ("ADDRESS_ISSUE".equals(reason)) return CustomerIntent.ADDRESS_UPDATE;
            }
            return CustomerIntent.CONFIRMATION;
        }
        // Do not use an ambiguous fallback affirmation or opt-out as authorization.
        if (fallback == null || fallback == CustomerIntent.CONFIRMATION || fallback == CustomerIntent.OPT_OUT) {
            return CustomerIntent.UNKNOWN;
        }
        return fallback;
    }

    public static boolean offTopic(String input) {
        String text = normalize(input);
        return contains(text, "cricket score", "match score", "who won the match", "recommend a good phone",
                "recommend a phone", "match kaun jeeta", "phone batao", "मैच कौन जीता", "स्कोर",
                "மேட்ச் யார்", "கிரிக்கெட் ஸ்கோர்");
    }

    public static String say(String language, String en, String he, String hi, String ta) {
        return switch (String.valueOf(language).toLowerCase(Locale.ROOT)) {
            case "hinglish", "hi-en", "hi_en" -> he;
            case "hi" -> hi;
            case "ta" -> ta;
            default -> en;
        };
    }

    public static String slotLabel(String language, String slot) {
        return switch (slot) {
            case "morning" -> say(language, "morning", "subah", "सुबह", "காலை");
            case "afternoon" -> say(language, "afternoon", "dopahar", "दोपहर", "மதியம்");
            case "evening" -> say(language, "evening", "shaam", "शाम", "மாலை");
            default -> slot;
        };
    }

    private static String normalize(String s) {
        return Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT).replace('’', '\'').replaceAll("\\s+", " ").strip();
    }

    private static boolean contains(String text, String... patterns) {
        for (String pattern : patterns) if (text.contains(pattern)) return true;
        return false;
    }

    private static boolean word(String text, String... words) {
        for (String word : words) {
            if (Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])" + Pattern.quote(word)
                    + "(?![\\p{L}\\p{N}])").matcher(text).find()) return true;
        }
        return false;
    }
}