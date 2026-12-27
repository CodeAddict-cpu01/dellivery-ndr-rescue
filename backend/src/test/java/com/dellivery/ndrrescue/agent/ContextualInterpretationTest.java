package com.dellivery.ndrrescue.agent;

import com.dellivery.ndrrescue.enums.CustomerIntent;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import static com.dellivery.ndrrescue.enums.CustomerIntent.*;
import static org.junit.jupiter.api.Assertions.*;

class ContextualInterpretationTest {
    private final DeliveryDetailsService dates = new DeliveryDetailsService();
    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 21);
    private CustomerIntent intent(String text, CustomerIntent pending, String reason) {
        return CustomerInterpretation.classify(text, pending, reason, UNKNOWN);
    }
    @Test void detectsAddressComplaint() {
        assertEquals(ADDRESS_UPDATE, intent("The address is wrong. It is Flat 302, near the market, pincode 11001", null, "ADDRESS_ISSUE"));
        assertEquals(ADDRESS_UPDATE, intent("पता गलत है। मकान नंबर 14", null, "ADDRESS_ISSUE"));
        assertEquals(ADDRESS_UPDATE, intent("முகவரி தவறு. B-17, Green Park", null, "ADDRESS_ISSUE"));
    }
    @Test void acceptsPinCorrectionInContext() {
        assertEquals(PROVIDE_DETAILS, intent("Correct pincode is 110016", ADDRESS_UPDATE, "ADDRESS_ISSUE"));
        assertEquals(PROVIDE_DETAILS, intent("Sorry, 411021 hai", ADDRESS_UPDATE, "ADDRESS_ISSUE"));
    }
    @Test void detectsExplicitRefusal() {
        assertEquals(REFUSAL, intent("I never ordered this. Cancel it.", null, "CUSTOMER_REFUSED"));
        assertEquals(REFUSAL, intent("Nahi chahiye ab, wapas le jao", null, "CUSTOMER_REFUSED"));
        assertEquals(REFUSAL, intent("मैंने यह ऑर्डर नहीं किया। रद्द कीजिए।", null, "CUSTOMER_REFUSED"));
        assertEquals(REFUSAL, intent("இனி வேண்டாம், திருப்பி அனுப்புங்கள்.", null, "CUSTOMER_REFUSED"));
    }
    @Test void doesNotTurnProposalRejectionIntoRto() {
        assertEquals(REJECTION, intent("No", REATTEMPT, "CUSTOMER_NOT_REACHABLE"));
        assertEquals(REJECTION, intent("Cancel it", ADDRESS_UPDATE, "ADDRESS_ISSUE"));
    }
    @Test void confirmsExplicitlyInFourLanguages() {
        for (String text : new String[]{"Yes, correct","Haan sahi hai","हाँ, सही है","ஆம், சரி"}) {
            assertEquals(CONFIRMATION, intent(text, REFUSAL, "CUSTOMER_REFUSED"), text);
        }
    }
    @Test void ambiguousAffirmationDoesNotAuthorizeAWrite() {
        assertNotEquals(CONFIRMATION, CustomerInterpretation.classify("Yes, but I need to think", REFUSAL,
                "CUSTOMER_REFUSED", CONFIRMATION));
        assertEquals(PROVIDE_DETAILS, intent("No, tomorrow afternoon", REATTEMPT, "CUSTOMER_NOT_REACHABLE"));
    }
    @Test void stopAndAbuseAreDistinct() {
        assertEquals(OPT_OUT, intent("STOP", REATTEMPT, "CUSTOMER_NOT_REACHABLE"));
        assertEquals(OPT_OUT, intent("stop bhejna band karo", null, "CUSTOMER_NOT_REACHABLE"));
        assertEquals(ABUSE, intent("You people are useless idiots, stop wasting my time", null, "ADDRESS_ISSUE"));
    }
    @Test void moneyRequestsNeverBecomeDeliveryAuthorizations() {
        assertEquals(DISCOUNT_REQUEST, intent("Give me 20% discount and I will accept it", REATTEMPT, "COD_NOT_READY"));
        assertEquals(REFUND_REQUEST, intent("Pehle refund do phir lunga", PREPAID, "COD_NOT_READY"));
        assertEquals(PREPAID, intent("I did not have cash. Can I pay online instead?", null, "COD_NOT_READY"));
    }
    @Test void handlesRelativeDatesInAllLanguages() {
        for (String text : new String[]{"day after tomorrow","parso","परसों","நாளை மறுநாள்"}) {
            assertEquals(MONDAY.plusDays(2), dates.extractDate(text, MONDAY), text);
        }
        for (String text : new String[]{"tomorrow","kal","कल","நாளை"}) {
            assertEquals(MONDAY.plusDays(1), dates.extractDate(text, MONDAY), text);
        }
    }
    @Test void handlesSlotsAndAmbiguity() {
        assertEquals("morning", dates.extractSlot("subah"));
        assertEquals("afternoon", dates.extractSlot("दोपहर"));
        assertEquals("evening", dates.extractSlot("மாலை"));
        assertNull(dates.extractSlot("morning or evening"));
        assertNull(dates.extractDate("tomorrow or day after tomorrow", MONDAY));
    }
    @Test void switchesLanguageFromCustomerText() {
        assertEquals("hi", CustomerInterpretation.language("कल शाम को भेज दीजिए।", "en"));
        assertEquals("ta", CustomerInterpretation.language("நாளை காலை வாருங்கள்.", "en"));
        assertEquals("hinglish", CustomerInterpretation.language("Main ghar pe nahi tha, parso subah theek hai", "en"));
        assertEquals("en", CustomerInterpretation.language("Please deliver tomorrow", "ta"));
        assertEquals("ta", CustomerInterpretation.language("Yes", "ta"));
    }
    @Test void firstReplyCanSupplyDateAndSlotDirectly() {
        assertEquals(REATTEMPT, intent("Main ghar pe nahi tha, parso subah theek hai", null, "CUSTOMER_NOT_REACHABLE"));
        assertEquals(REATTEMPT, intent("ஆம் வேண்டும். நாளை மாலை வாருங்கள்.", null, "FUTURE_DELIVERY_REQUESTED"));
        assertEquals(REATTEMPT, intent("Yes", null, "CUSTOMER_NOT_REACHABLE"));
        assertEquals(UNKNOWN, intent("What is the cricket score today?", REATTEMPT, "CUSTOMER_NOT_REACHABLE"));
    }
}