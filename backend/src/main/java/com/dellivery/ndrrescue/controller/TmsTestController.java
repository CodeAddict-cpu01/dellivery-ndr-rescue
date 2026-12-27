package com.dellivery.ndrrescue.controller;

import com.dellivery.ndrrescue.client.TmsClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;

@RestController
@RequestMapping("/api/test/tms")
@ConditionalOnProperty(
        name = "tms.test-enabled",
        havingValue = "true"
)
public class TmsTestController {

    private final TmsClient tmsClient;

    public TmsTestController(TmsClient tmsClient) {
        this.tmsClient = tmsClient;
    }

    @GetMapping("/connection")
    public Map<String, Object> testConnection() {

        String apiKey = tmsClient.defaultApiKey();

        Map<String, Object> response =
                tmsClient.getNdrEvents(apiKey, "open", 1);

        List<?> records = (List<?>) response.get("data");

        Map<String, Object> result = new LinkedHashMap<>();

        result.put("status", "success");
        result.put("message", "TMS connection successful");
        result.put("records_received", records.size());
        result.put("total", response.get("total"));
        result.put("page", response.get("page"));
        result.put("next_page", response.get("next_page"));

        return result;
    }

    @GetMapping("/pagination")
    public Map<String, Object> testPagination() {

        String apiKey = tmsClient.defaultApiKey();

        Map<String, Object> firstPage =
                tmsClient.getNdrEvents(apiKey, "open", 1);

        Object nextPage = firstPage.get("next_page");

        if (nextPage == null) {
            return Map.of(
                    "status", "single_page",
                    "message", "No additional page available"
            );
        }

        Map<String, Object> secondPage =
                tmsClient.getNdrEvents(
                        apiKey,
                        "open",
                        Integer.parseInt(nextPage.toString())
                );

        return Map.of(
                "status", "success",
                "first_page", firstPage.get("page"),
                "second_page", secondPage.get("page"),
                "second_page_records",
                ((List<?>) secondPage.get("data")).size()
        );
    }

    @GetMapping("/shipment")
    public Map<String, Object> testShipment() {

        String apiKey = tmsClient.defaultApiKey();

        Map<String, Object> response =
                tmsClient.getNdrEvents(apiKey, "open", 1);

        List<?> records = (List<?>) response.get("data");

        if (records.isEmpty()) {
            return Map.of("status", "no_records");
        }

        Map<?, ?> event = (Map<?, ?>) records.get(0);

        String awb = String.valueOf(event.get("awb"));

        Map<String, Object> shipment =
                tmsClient.getShipment(apiKey, awb);

        Map<String, Object> result = new LinkedHashMap<>();

        result.put("connection", "success");
        result.put("shipment_found", true);
        result.put("shipment_status", shipment.get("status"));
        result.put("payment_mode", shipment.get("payment_mode"));

        return result;
    }

    @GetMapping("/pincode/{pincode}")
    public Map<String, Object> testPincode(
            @PathVariable String pincode
    ) {
        return tmsClient.checkPincode(
                tmsClient.defaultApiKey(),
                pincode
        );
    }
}