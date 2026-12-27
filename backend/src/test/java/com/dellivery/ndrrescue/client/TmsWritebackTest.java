package com.dellivery.ndrrescue.client;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.NONE
)
@EnabledIfEnvironmentVariable(
    named = "TMS_TEST_API_KEY",
    matches = ".+"
)
@EnabledIfEnvironmentVariable(
    named = "TMS_TEST_AWB",
    matches = ".+"
)
class TmsWritebackTest {

    @Autowired
    private TmsClient tmsClient;

    @Test
    void testReattemptAndIdempotency() {

        String apiKey = System.getenv("TMS_TEST_API_KEY");
        String awb = System.getenv("TMS_TEST_AWB");

        LocalDate date = LocalDate.now(
                ZoneId.of("Asia/Kolkata")
        ).plusDays(1);

        if (date.getDayOfWeek() == DayOfWeek.SUNDAY) {
            date = date.plusDays(1);
        }

        String idempotencyKey =
                "test-reattempt-" + UUID.randomUUID();

        // Step 1: Retrieve initial shipment state

        Map<String, Object> before =
                tmsClient.getShipment(apiKey, awb);

        assertEquals("NDR", before.get("status"));

        System.out.println("Initial shipment verified");

        // Step 2: Schedule delivery reattempt

        Map<String, Object> firstResponse =
                tmsClient.scheduleReattempt(
                        apiKey,
                        awb,
                        date.toString(),
                        "morning",
                        "Synthetic integration test",
                        idempotencyKey
                );

        assertFalse(firstResponse.isEmpty());

        System.out.println("Reattempt request successful");

        // Step 3: Verify shipment after first write

        Map<String, Object> afterFirst =
                tmsClient.getShipment(apiKey, awb);

        assertInstanceOf(
                Map.class,
                afterFirst.get("next_attempt")
        );

        Map<?, ?> nextAttempt =
                (Map<?, ?>) afterFirst.get("next_attempt");

        assertEquals(
                date.toString(),
                nextAttempt.get("date")
        );

        assertEquals(
                "morning",
                nextAttempt.get("slot")
        );

        assertInstanceOf(
                List.class,
                afterFirst.get("timeline")
        );

        List<?> firstTimeline =
                (List<?>) afterFirst.get("timeline");

        System.out.println("Delivery date and slot verified");

        // Step 4: Repeat with the SAME idempotency key

        Map<String, Object> duplicateResponse =
                tmsClient.scheduleReattempt(
                        apiKey,
                        awb,
                        date.toString(),
                        "morning",
                        "Synthetic integration test",
                        idempotencyKey
                );

        assertFalse(duplicateResponse.isEmpty());

        // Step 5: Verify no duplicate timeline event

        Map<String, Object> afterDuplicate =
                tmsClient.getShipment(apiKey, awb);

        assertInstanceOf(
                List.class,
                afterDuplicate.get("timeline")
        );

        List<?> duplicateTimeline =
                (List<?>) afterDuplicate.get("timeline");

        assertEquals(
                firstTimeline.size(),
                duplicateTimeline.size(),
                "Duplicate request created an extra timeline event"
        );

        assertEquals(
                afterFirst.get("next_attempt"),
                afterDuplicate.get("next_attempt")
        );

        System.out.println("Duplicate request handled safely");
        System.out.println("Idempotency test PASSED");
    }
}