package com.dellivery.ndrrescue.safety;
import org.springframework.stereotype.Service;
@Service
public class PiiMaskingService {
    public String mask(String text) {
        if (text == null) {
            return null;
        }
        String result = text;
        result = result.replaceAll(
                "(?i)[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}",
                "[EMAIL]"
        );
        result = result.replaceAll(
                "(?<!\\d)(?:\\d[ -]?){12,19}(?!\\d)",
                "[SENSITIVE_NUMBER]"
        );
        result = result.replaceAll(
                "(?<!\\d)(?:\\+91[\\s-]?)?[6-9](?:[\\s-]?\\d){9}(?!\\d)",
                "[PHONE]"
        );
        result = result.replaceAll(
                "(?i)\\b(OTP|PIN|CVV)\\s*[:=]?\\s*\\d{3,8}\\b",
                "$1 [REDACTED]"
        );
        return result;
    }
}