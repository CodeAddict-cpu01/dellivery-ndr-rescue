package com.dellivery.ndrrescue.agent;
import com.dellivery.ndrrescue.enums.CustomerIntent;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
class IntentRecognitionServiceTest {
    private final IntentRecognitionService service =
            new IntentRecognitionService();
    @Test
    void testEnglish() {
        assertEquals(CustomerIntent.REATTEMPT,
                service.detect("Please deliver again"));
        assertEquals(CustomerIntent.PREPAID,
                service.detect("I want to pay online"));
        assertEquals(CustomerIntent.ADDRESS_UPDATE,
                service.detect("My address is wrong, change address"));
    }
    @Test
    void testHinglish() {
        assertEquals(CustomerIntent.REFUSAL,
                service.detect("Mujhe parcel nahi chahiye"));
        assertEquals(CustomerIntent.CONFIRMATION,
                service.detect("Haan"));
    }
    @Test
    void testHindi() {
        assertEquals(CustomerIntent.REFUSAL,
                service.detect("मुझे पार्सल नहीं चाहिए"));
        assertEquals(CustomerIntent.PROVIDE_DETAILS,
                service.detect("कल सुबह"));
    }
    @Test
    void testTamil() {
        assertEquals(CustomerIntent.PROVIDE_DETAILS,
                service.detect("நாளை காலை"));
        assertEquals(CustomerIntent.CONFIRMATION,
                service.detect("ஆம்"));
    }
    @Test
    void testStopPriority() {
        assertEquals(CustomerIntent.OPT_OUT,
                service.detect("STOP"));
        assertEquals(CustomerIntent.OPT_OUT,
                service.detect("Stop messaging, I want a refund"));
    }
    @Test
    void testRestrictedRequests() {
        assertEquals(CustomerIntent.REFUND_REQUEST,
                service.detect("I want a refund"));
        assertEquals(CustomerIntent.DISCOUNT_REQUEST,
                service.detect("Give me a discount"));
        assertEquals(CustomerIntent.HUMAN_REQUEST,
                service.detect("Connect me to a human agent"));
    }
    @Test
    void testNegatedAction() {
        assertEquals(CustomerIntent.UNKNOWN,
                service.detect("I don't pay online"));
    }
}