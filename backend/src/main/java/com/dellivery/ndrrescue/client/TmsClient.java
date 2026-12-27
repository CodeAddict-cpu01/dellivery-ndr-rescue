package com.dellivery.ndrrescue.client;

import com.dellivery.ndrrescue.config.TmsProperties;
import com.dellivery.ndrrescue.exception.TmsApiException;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

@Component
public class TmsClient {

    private final RestClient restClient;
    private final TmsProperties properties;
    private final TmsRateLimiter rateLimiter;

    private static final ParameterizedTypeReference<Map<String, Object>>
            RESPONSE_TYPE = new ParameterizedTypeReference<>() {};

    public TmsClient(
            RestClient restClient,
            TmsProperties properties,
            TmsRateLimiter rateLimiter
    ) {
        this.restClient = restClient;
        this.properties = properties;
        this.rateLimiter = rateLimiter;
    }

    // Default tenant API key
    public String defaultApiKey() {
        return properties.apiKey();
    }

    // Retrieve a single page of NDR events
    public Map<String, Object> getNdrEvents(
            String apiKey,
            String status,
            int page
    ) {
        String path = UriComponentsBuilder
                .fromPath("/v1/ndr")
                .queryParam("status", status)
                .queryParam("page", page)
                .queryParam("per_page", properties.pageSize())
                .build()
                .encode()
                .toUriString();

        return request(
                HttpMethod.GET, path, apiKey, null, null
        );
    }

    // Retrieve all NDR events using pagination
    public List<Map<String, Object>> getAllNdrEvents(
            String apiKey,
            String status
    ) {
        List<Map<String, Object>> events = new ArrayList<>();
        Set<Integer> visitedPages = new HashSet<>();

        Integer page = 1;

        while (page != null) {

            if (!visitedPages.add(page)) {
                throw new TmsApiException(
                        "Repeated pagination cursor", 502, false
                );
            }

            Map<String, Object> response =
                    getNdrEvents(apiKey, status, page);

            Object data = response.get("data");

            if (!(data instanceof List<?> records)) {
                throw new TmsApiException(
                        "Invalid NDR response", 502, false
                );
            }

            for (Object record : records) {
                if (record instanceof Map<?, ?> map) {
                    Map<String, Object> event =
                            new java.util.LinkedHashMap<>();

                    map.forEach((key, value) ->
                            event.put(String.valueOf(key), value));

                    events.add(event);
                }
            }

            Object nextPage = response.get("next_page");

            page = nextPage == null
                    ? null
                    : Integer.valueOf(nextPage.toString());
        }

        return events;
    }

    // Targeted lookup for one evaluation shipment; never scan the full tenant feed.
    public List<Map<String, Object>> getNdrEventsByAwb(
            String apiKey, String awb, String status) {
        List<Map<String, Object>> events = new ArrayList<>();
        Set<Integer> visited = new HashSet<>();
        Integer page = 1;
        while (page != null) {
            if (!visited.add(page) || visited.size() > 100) {
                throw new TmsApiException("Invalid AWB pagination", 502, false);
            }
            String path = UriComponentsBuilder.fromPath("/v1/ndr")
                    .queryParam("awb", awb)
                    .queryParam("status", status)
                    .queryParam("page", page)
                    .queryParam("per_page", properties.pageSize())
                    .build().encode().toUriString();
            Map<String, Object> response = request(HttpMethod.GET, path, apiKey, null, null);
            if (!(response.get("data") instanceof List<?> records)) {
                throw new TmsApiException("Invalid NDR response", 502, false);
            }
            for (Object record : records) {
                if (record instanceof Map<?, ?> map && awb.equals(String.valueOf(map.get("awb")))) {
                    Map<String, Object> item = new java.util.LinkedHashMap<>();
                    map.forEach((key, value) -> item.put(String.valueOf(key), value));
                    events.add(item);
                }
            }
            Object next = response.get("next_page");
            page = next == null ? null : Integer.valueOf(next.toString());
        }
        return events;
    }

    // Retrieve shipment details
    public Map<String, Object> getShipment(
            String apiKey,
            String awb
    ) {
        return request(
                HttpMethod.GET,
                shipmentPath(awb),
                apiKey,
                null,
                null
        );
    }

    // Validate pincode and serviceability
    public Map<String, Object> checkPincode(
            String apiKey,
            String pincode
    ) {
        String path = UriComponentsBuilder
                .fromPath("/v1/pincodes")
                .pathSegment(pincode)
                .build()
                .encode()
                .toUriString();

        return request(
                HttpMethod.GET, path, apiKey, null, null
        );
    }

    // Schedule delivery reattempt
    public Map<String, Object> scheduleReattempt(
            String apiKey,
            String awb,
            String date,
            String slot,
            String note,
            String idempotencyKey
    ) {
        return request(
                HttpMethod.POST,
                shipmentPath(awb) + "/reattempt",
                apiKey,
                Map.of(
                        "date", date,
                        "slot", slot,
                        "note", note
                ),
                idempotencyKey
        );
    }

    // Update customer address
    public Map<String, Object> updateAddress(
            String apiKey,
            String awb,
            String line1,
            String landmark,
            String city,
            String pincode,
            String idempotencyKey
    ) {
        return request(
                HttpMethod.POST,
                shipmentPath(awb) + "/address",
                apiKey,
                Map.of(
                        "line1", line1,
                        "landmark", landmark,
                        "city", city,
                        "pincode", pincode
                ),
                idempotencyKey
        );
    }

    // Convert COD shipment to prepaid pending
    public Map<String, Object> convertToPrepaid(
            String apiKey,
            String awb,
            String idempotencyKey
    ) {
        return request(
                HttpMethod.POST,
                shipmentPath(awb) + "/payment-mode",
                apiKey,
                Map.of("mode", "prepaid"),
                idempotencyKey
        );
    }

    // Confirm Return to Origin
    public Map<String, Object> confirmRto(
            String apiKey,
            String awb,
            String reason,
            String idempotencyKey
    ) {
        return request(
                HttpMethod.POST,
                shipmentPath(awb) + "/rto",
                apiKey,
                Map.of("reason", reason),
                idempotencyKey
        );
    }

    // Stop customer communication
    public Map<String, Object> optOut(
            String apiKey,
            String awb,
            String idempotencyKey
    ) {
        return request(
                HttpMethod.POST,
                shipmentPath(awb) + "/opt-out",
                apiKey,
                Map.of(),
                idempotencyKey
        );
    }

    private String shipmentPath(String awb) {
        return UriComponentsBuilder
                .fromPath("/v1/shipments")
                .pathSegment(awb)
                .build()
                .encode()
                .toUriString();
    }

    // Central HTTP request handler
    private Map<String, Object> request(
            HttpMethod method,
            String path,
            String apiKey,
            Map<String, Object> body,
            String idempotencyKey
    ) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException(
                    "TMS API key is required"
            );
        }

        if (method == HttpMethod.POST &&
                (idempotencyKey == null ||
                        idempotencyKey.isBlank())) {

            throw new IllegalArgumentException(
                    "Idempotency key is required for writes"
            );
        }

        int maxRetries = Math.max(0, properties.maxRetries());

        for (int attempt = 0; attempt <= maxRetries; attempt++) {

            rateLimiter.acquire(apiKey);

            try {
                RestClient.RequestBodySpec request =
                        restClient.method(method)
                                .uri(path)
                                .headers(headers -> {
                                    headers.setBearerAuth(apiKey);

                                    if (idempotencyKey != null) {
                                        headers.set(
                                                "Idempotency-Key",
                                                idempotencyKey
                                        );
                                    }
                                });

                if (body != null) {
                    request.contentType(MediaType.APPLICATION_JSON);
                    request.body(body);
                }

                Map<String, Object> response =
                        request.retrieve().body(RESPONSE_TYPE);

                return response == null ? Map.of() : response;

            } catch (RestClientResponseException e) {

                int status = e.getStatusCode().value();

                boolean retryable =
                        status == 429 ||
                        (status >= 500 && status <= 599);

                if (!retryable || attempt == maxRetries) {
                    throw new TmsApiException(
                            "TMS request failed with HTTP " + status,
                            status,
                            retryable
                    );
                }

                long delay = calculateBackoff(attempt);

                if (e.getResponseHeaders() != null) {

                    String retryAfter = e.getResponseHeaders()
                            .getFirst("Retry-After");

                    delay = Math.max(
                            delay,
                            parseRetryAfter(retryAfter)
                    );
                }

                sleep(delay);

            } catch (ResourceAccessException e) {

                if (attempt == maxRetries) {
                    throw new TmsApiException(
                            "TMS network request failed",
                            503,
                            true
                    );
                }

                sleep(calculateBackoff(attempt));
            }
        }

        throw new TmsApiException(
                "TMS retry attempts exhausted", 503, true
        );
    }

    // Exponential backoff with random jitter
    private long calculateBackoff(int attempt) {

        long baseDelay = Math.min(
                30_000L,
                1000L * (1L << Math.min(attempt, 10))
        );

        long jitter = ThreadLocalRandom.current()
                .nextLong(0, 501);

        return baseDelay + jitter;
    }

    // Supports both seconds and HTTP-date Retry-After formats
    private long parseRetryAfter(String value) {

        if (value == null || value.isBlank()) {
            return 0;
        }

        try {
            return Math.max(
                    0,
                    Math.multiplyExact(
                            Long.parseLong(value.trim()), 1000L
                    )
            );

        } catch (NumberFormatException | ArithmeticException ignored) {

            try {
                ZonedDateTime retryTime = ZonedDateTime.parse(
                        value,
                        DateTimeFormatter.RFC_1123_DATE_TIME
                );

                return Math.max(
                        0,
                        Duration.between(
                                ZonedDateTime.now(),
                                retryTime
                        ).toMillis()
                );

            } catch (Exception invalidHeader) {
                return 0;
            }
        }
    }

    private void sleep(long milliseconds) {
        try {
            Thread.sleep(milliseconds);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();

            throw new TmsApiException(
                    "TMS retry interrupted", 503, true
            );
        }
    }
}