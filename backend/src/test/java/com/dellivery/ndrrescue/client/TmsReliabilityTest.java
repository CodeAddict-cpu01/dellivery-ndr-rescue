package com.dellivery.ndrrescue.client;

import com.dellivery.ndrrescue.config.TmsProperties;
import com.dellivery.ndrrescue.exception.TmsApiException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.NONE
)
class TmsReliabilityTest {

    private static final String API_KEY = "mock-test-key";

    private static final HttpServer server = createServer();

    @Autowired
    private TmsClient tmsClient;

    private static HttpServer createServer() {
        try {
            HttpServer server = HttpServer.create(
                    new InetSocketAddress("127.0.0.1", 0),
                    0
            );

            server.start();
            return server;

        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void configureProperties(
            DynamicPropertyRegistry registry
    ) {
        registry.add(
                "tms.base-url",
                () -> "http://127.0.0.1:"
                        + server.getAddress().getPort()
        );

        registry.add("tms.api-key", () -> API_KEY);
        registry.add("tms.max-retries", () -> 2);
        registry.add("tms.timeout-seconds", () -> 3);
        registry.add("tms.rate-limit", () -> 30);
        registry.add("tms.test-enabled", () -> false);
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
    }

    private static void respond(
            HttpExchange exchange,
            int status,
            String json
    ) throws IOException {

        byte[] bytes = json.getBytes(
                StandardCharsets.UTF_8
        );

        exchange.getResponseHeaders().set(
                "Content-Type",
                "application/json"
        );

        exchange.sendResponseHeaders(
                status,
                bytes.length
        );

        try (var output = exchange.getResponseBody()) {
            output.write(bytes);
        } finally {
            exchange.close();
        }
    }

    // Test 1: Recover from HTTP 429
    @Test
    void testRateLimitRetry() {

        AtomicInteger requests = new AtomicInteger();
        AtomicLong firstRequestTime = new AtomicLong();
        AtomicLong secondRequestTime = new AtomicLong();

        server.createContext(
                "/v1/shipments/TEST429",
                exchange -> {

                    int count = requests.incrementAndGet();

                    if (count == 1) {

                        firstRequestTime.set(System.nanoTime());

                        exchange.getResponseHeaders()
                                .set("Retry-After", "3");

                        respond(
                                exchange,
                                429,
                                "{\"error\":\"Rate limited\"}"
                        );

                    } else {

                        secondRequestTime.set(System.nanoTime());

                        respond(
                                exchange,
                                200,
                                "{\"status\":\"NDR\"}"
                        );
                    }
                }
        );

        Map<String, Object> result =
                tmsClient.getShipment(API_KEY, "TEST429");

        assertEquals("NDR", result.get("status"));
        assertEquals(2, requests.get());

        long elapsedMs =
                (secondRequestTime.get()
                        - firstRequestTime.get()) / 1_000_000;

        assertTrue(
                elapsedMs >= 2900,
                "Retry-After was not respected"
        );

        System.out.println("HTTP 429 retry PASSED");
    }

    // Test 2: Recover from HTTP 503
    @Test
    void testServerFailureRetry() {

        AtomicInteger requests = new AtomicInteger();

        server.createContext(
                "/v1/shipments/TEST503",
                exchange -> {

                    if (requests.incrementAndGet() <= 2) {

                        respond(
                                exchange,
                                503,
                                "{\"error\":\"Unavailable\"}"
                        );

                    } else {

                        respond(
                                exchange,
                                200,
                                "{\"status\":\"NDR\"}"
                        );
                    }
                }
        );

        Map<String, Object> result =
                tmsClient.getShipment(API_KEY, "TEST503");

        assertEquals("NDR", result.get("status"));
        assertEquals(3, requests.get());

        System.out.println("HTTP 503 recovery PASSED");
    }

    // Test 3: Successful write with lost response
    @Test
    void testLostResponseAfterWrite() {

        AtomicInteger requests = new AtomicInteger();
        AtomicInteger actualWrites = new AtomicInteger();

        Set<String> processedKeys =
                ConcurrentHashMap.newKeySet();

        String expectedKey = "lost-response-test-key";

        server.createContext(
                "/v1/shipments/TESTLOST/reattempt",
                exchange -> {

                    int count = requests.incrementAndGet();

                    exchange.getRequestBody().readAllBytes();

                    String receivedKey =
                            exchange.getRequestHeaders()
                                    .getFirst("Idempotency-Key");

                    if (!expectedKey.equals(receivedKey)) {

                        respond(
                                exchange,
                                400,
                                "{\"error\":\"Invalid key\"}"
                        );

                        return;
                    }

                    if (processedKeys.add(receivedKey)) {
                        actualWrites.incrementAndGet();
                    }

                    if (count == 1) {

                        // Write succeeded, but connection closes
                        // before the client receives a response.

                        exchange.close();

                    } else {

                        respond(
                                exchange,
                                200,
                                "{\"status\":\"REATTEMPT_SCHEDULED\"}"
                        );
                    }
                }
        );

        Map<String, Object> result =
                tmsClient.scheduleReattempt(
                        API_KEY,
                        "TESTLOST",
                        "2026-12-24",
                        "morning",
                        "Mock lost-response test",
                        expectedKey
                );

        assertEquals(
                "REATTEMPT_SCHEDULED",
                result.get("status")
        );

        assertEquals(2, requests.get());
        assertEquals(1, actualWrites.get());
        assertEquals(1, processedKeys.size());

        System.out.println("Lost-response recovery PASSED");
    }

    // Test 4: Do not retry invalid authentication
    @Test
    void testUnauthorizedNoRetry() {

        AtomicInteger requests = new AtomicInteger();

        server.createContext(
                "/v1/shipments/TEST401",
                exchange -> {

                    requests.incrementAndGet();

                    respond(
                            exchange,
                            401,
                            "{\"error\":\"Unauthorized\"}"
                    );
                }
        );

        TmsApiException exception = assertThrows(
                TmsApiException.class,
                () -> tmsClient.getShipment(
                        API_KEY,
                        "TEST401"
                )
        );

        assertEquals(401, exception.getStatusCode());
        assertFalse(exception.isRetryable());
        assertEquals(1, requests.get());

        System.out.println("HTTP 401 no-retry PASSED");
    }

    // Test 5: Stop after retry limit is exhausted
    @Test
    void testRetryExhaustion() {

        AtomicInteger requests = new AtomicInteger();

        server.createContext(
                "/v1/shipments/TESTEXHAUST",
                exchange -> {

                    requests.incrementAndGet();

                    respond(
                            exchange,
                            503,
                            "{\"error\":\"Unavailable\"}"
                    );
                }
        );

        TmsApiException exception = assertThrows(
                TmsApiException.class,
                () -> tmsClient.getShipment(
                        API_KEY,
                        "TESTEXHAUST"
                )
        );

        assertEquals(503, exception.getStatusCode());
        assertTrue(exception.isRetryable());

        // Initial request + 2 retries
        assertEquals(3, requests.get());

        System.out.println("Retry exhaustion PASSED");
    }
}