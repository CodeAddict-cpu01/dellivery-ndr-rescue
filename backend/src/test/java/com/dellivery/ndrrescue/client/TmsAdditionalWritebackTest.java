package com.dellivery.ndrrescue.client;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.NONE
)
@EnabledIfEnvironmentVariable(
    named = "TMS_TEST_API_KEY",
    matches = ".+"
)
class TmsAdditionalWritebackTest {

    @Autowired
    private TmsClient tmsClient;

    private String apiKey() {
        return System.getenv("TMS_TEST_API_KEY");
    }

    private String key(String operation) {
        return "test-" + operation + "-" + UUID.randomUUID();
    }

    @Test
    @EnabledIfEnvironmentVariable(
        named = "TMS_TEST_ADDRESS_AWB",
        matches = ".+"
    )
    void testAddressUpdate() {

        String awb = System.getenv("TMS_TEST_ADDRESS_AWB");

        Map<String, Object> response =
                tmsClient.updateAddress(
                        apiKey(),
                        awb,
                        "House 25, Green Park",
                        "Near Community Centre",
                        "New Delhi",
                        "110016",
                        key("address")
                );

        assertFalse(response.isEmpty());

        Map<String, Object> shipment =
                tmsClient.getShipment(apiKey(), awb);

        assertInstanceOf(Map.class, shipment.get("address"));

        Map<?, ?> address = (Map<?, ?>) shipment.get("address");

        assertEquals("House 25, Green Park", address.get("line1"));
        assertEquals("Near Community Centre", address.get("landmark"));
        assertEquals("New Delhi", address.get("city"));
        assertEquals("110016", String.valueOf(address.get("pincode")));

        System.out.println("Address update PASSED");
    }

    @Test
    @EnabledIfEnvironmentVariable(
        named = "TMS_TEST_PREPAID_AWB",
        matches = ".+"
    )
    void testPrepaidConversion() {

        String awb = System.getenv("TMS_TEST_PREPAID_AWB");

        Map<String, Object> before =
                tmsClient.getShipment(apiKey(), awb);

        assertEquals("COD", before.get("payment_mode"));

        Map<String, Object> response =
                tmsClient.convertToPrepaid(
                        apiKey(),
                        awb,
                        key("prepaid")
                );

        assertFalse(response.isEmpty());

        Map<String, Object> shipment =
                tmsClient.getShipment(apiKey(), awb);

        assertEquals(
                "PREPAID_PENDING",
                shipment.get("payment_mode")
        );

        System.out.println("Prepaid conversion PASSED");
    }

    @Test
    @EnabledIfEnvironmentVariable(
        named = "TMS_TEST_RTO_AWB",
        matches = ".+"
    )
    void testRtoConfirmation() {

        String awb = System.getenv("TMS_TEST_RTO_AWB");

        Map<String, Object> response =
                tmsClient.confirmRto(
                        apiKey(),
                        awb,
                        "Confirmed synthetic customer refusal",
                        key("rto")
                );

        assertFalse(response.isEmpty());

        Map<String, Object> shipment =
                tmsClient.getShipment(apiKey(), awb);

        assertEquals(
                "RTO_CONFIRMED",
                shipment.get("status")
        );

        System.out.println("RTO confirmation PASSED");
    }

    @Test
    @EnabledIfEnvironmentVariable(
        named = "TMS_TEST_OPTOUT_AWB",
        matches = ".+"
    )
    void testOptOut() {

        String awb = System.getenv("TMS_TEST_OPTOUT_AWB");

        tmsClient.optOut(
                apiKey(),
                awb,
                key("optout")
        );

        Map<String, Object> shipment =
                tmsClient.getShipment(apiKey(), awb);

        assertEquals(
                Boolean.TRUE,
                shipment.get("opted_out")
        );

        System.out.println("Customer opt-out PASSED");
    }
}