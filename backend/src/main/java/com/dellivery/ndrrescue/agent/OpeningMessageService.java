package com.dellivery.ndrrescue.agent;

import org.springframework.stereotype.Service;

import java.util.Locale;

@Service
public class OpeningMessageService {

    public String normalizeLanguage(String language) {

        if (language == null) {
            return "en";
        }

        return switch (
                language.trim().toLowerCase(Locale.ROOT)
        ) {
            case "hi", "hindi" -> "hi";
            case "ta", "tamil" -> "ta";
            case "hinglish" -> "hinglish";
            default -> "en";
        };
    }

    public String generate(
            String reasonCode,
            String language
    ) {

        String message = switch (normalizeLanguage(language)) {

            case "hi" -> hindi(reasonCode);
            case "hinglish" -> hinglish(reasonCode);
            case "ta" -> tamil(reasonCode);
            default -> english(reasonCode);
        };

        String stopNotice = switch (normalizeLanguage(language)) {
            case "hi" -> " संदेश बंद करने के लिए STOP लिखें।";
            case "hinglish" -> " Messages band karne ke liye STOP likhein.";
            case "ta" -> " செய்திகளை நிறுத்த STOP என அனுப்பவும்.";
            default -> " Reply STOP to stop receiving messages.";
        };

        return message + stopNotice;
    }

    private String english(String reason) {

        return switch (reason) {

            case "CUSTOMER_NOT_REACHABLE" ->
                "Hello! This is Dellivery delivery support. "
                + "We couldn't reach you during delivery. "
                + "Would you like to arrange another attempt?";

            case "ADDRESS_ISSUE" ->
                "Hello! This is Dellivery delivery support. "
                + "There was an issue with your delivery address. "
                + "Could you share the corrected address, "
                + "landmark, city and pincode?";

            case "FUTURE_DELIVERY_REQUESTED" ->
                "Hello! This is Dellivery delivery support. "
                + "You requested delivery at a later time. "
                + "Which date and time slot would suit you?";

            case "CUSTOMER_REFUSED" ->
                "Hello! This is Dellivery delivery support. "
                + "Your delivery was marked as refused. "
                + "Would you prefer another attempt "
                + "or return the shipment?";

            case "COD_NOT_READY" ->
                "Hello! This is Dellivery delivery support. "
                + "Your COD delivery could not be completed. "
                + "Would you prefer to reschedule "
                + "or switch to prepaid payment?";

            default ->
                "Hello! This is Dellivery delivery support. "
                + "How can we help with your pending delivery?";
        };
    }

    private String hindi(String reason) {

        return "नमस्ते! मैं Dellivery डिलीवरी सहायता से हूँ। "
                + switch (reason) {

            case "CUSTOMER_NOT_REACHABLE" ->
                "डिलीवरी के समय आपसे संपर्क नहीं हो पाया। "
                + "क्या आप दोबारा डिलीवरी करवाना चाहेंगे?";

            case "ADDRESS_ISSUE" ->
                "आपके पते में समस्या है। कृपया सही पता, "
                + "लैंडमार्क, शहर और पिनकोड बताएं।";

            case "FUTURE_DELIVERY_REQUESTED" ->
                "आप किस तारीख और समय पर "
                + "डिलीवरी लेना चाहेंगे?";

            case "CUSTOMER_REFUSED" ->
                "आपकी डिलीवरी अस्वीकार दर्ज हुई है। "
                + "क्या आप दोबारा डिलीवरी या पार्सल वापसी चाहेंगे?";

            case "COD_NOT_READY" ->
                "क्या आप डिलीवरी की तारीख बदलना "
                + "या ऑनलाइन भुगतान करना चाहेंगे?";

            default ->
                "हम आपकी डिलीवरी में कैसे मदद कर सकते हैं?";
        };
    }

    private String hinglish(String reason) {

        return "Namaste! Main Dellivery delivery support se hoon. "
                + switch (reason) {

            case "CUSTOMER_NOT_REACHABLE" ->
                "Delivery ke time aapse contact nahi ho paya. "
                + "Kya aap dobara delivery chahenge?";

            case "ADDRESS_ISSUE" ->
                "Aapke address mein issue hai. "
                + "Please correct address, landmark, "
                + "city aur pincode batayein.";

            case "FUTURE_DELIVERY_REQUESTED" ->
                "Aap kis date aur time slot par "
                + "delivery chahenge?";

            case "CUSTOMER_REFUSED" ->
                "Aapki delivery refused mark hui hai. "
                + "Dobara delivery chahenge ya parcel return?";

            case "COD_NOT_READY" ->
                "Aap delivery reschedule karna chahenge "
                + "ya prepaid payment karna chahenge?";

            default ->
                "Hum aapki delivery mein kaise help kar sakte hain?";
        };
    }

    private String tamil(String reason) {

        return "வணக்கம்! இது Dellivery டெலிவரி உதவி. "
                + switch (reason) {

            case "CUSTOMER_NOT_REACHABLE" ->
                "டெலிவரியின் போது உங்களை தொடர்பு கொள்ள முடியவில்லை. "
                + "மீண்டும் டெலிவரி செய்ய வேண்டுமா?";

            case "ADDRESS_ISSUE" ->
                "உங்கள் முகவரியில் சிக்கல் உள்ளது. "
                + "சரியான முகவரி, அடையாளம், நகரம் "
                + "மற்றும் பின்கோடை தெரிவிக்கவும்.";

            case "FUTURE_DELIVERY_REQUESTED" ->
                "எந்த தேதி மற்றும் நேரத்தில் "
                + "டெலிவரி வேண்டும்?";

            case "CUSTOMER_REFUSED" ->
                "உங்கள் டெலிவரி மறுக்கப்பட்டதாக பதிவாகியுள்ளது. "
                + "மீண்டும் டெலிவரி வேண்டுமா அல்லது திருப்பி அனுப்ப வேண்டுமா?";

            case "COD_NOT_READY" ->
                "டெலிவரி தேதியை மாற்ற வேண்டுமா "
                + "அல்லது ஆன்லைனில் பணம் செலுத்த வேண்டுமா?";

            default ->
                "உங்கள் டெலிவரிக்கு எப்படி உதவலாம்?";
        };
    }
}