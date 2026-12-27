package com.dellivery.ndrrescue.client;

import com.dellivery.ndrrescue.config.TmsProperties;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

@Component
public class TmsRateLimiter {

    private final long intervalNanos;

    private final ConcurrentHashMap<String, RateState> states =
            new ConcurrentHashMap<>();

    public TmsRateLimiter(TmsProperties properties) {

        if (properties.rateLimit() <= 0) {
            throw new IllegalArgumentException(
                    "TMS rate limit must be positive"
            );
        }

        this.intervalNanos = (long) Math.ceil(
                TimeUnit.MINUTES.toNanos(1)
                        / (double) properties.rateLimit()
        );
    }

    public void acquire(String apiKey) {

        String keyHash = hashKey(apiKey);

        RateState state = states.computeIfAbsent(
                keyHash,
                key -> new RateState()
        );

        synchronized (state) {

            while (state.initialized) {

                long elapsed = System.nanoTime()
                        - state.lastRequestNanos;

                long waitNanos = intervalNanos - elapsed;

                if (waitNanos <= 0) {
                    break;
                }

                try {
                    TimeUnit.NANOSECONDS.sleep(waitNanos);
                } catch (InterruptedException e) {

                    Thread.currentThread().interrupt();

                    throw new IllegalStateException(
                            "TMS rate limiter interrupted", e
                    );
                }
            }

            state.lastRequestNanos = System.nanoTime();
            state.initialized = true;
        }
    }

    private String hashKey(String apiKey) {

        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException(
                    "TMS API key is required"
            );
        }

        try {
            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            byte[] hash = digest.digest(
                    apiKey.getBytes(StandardCharsets.UTF_8)
            );

            return HexFormat.of().formatHex(hash);

        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(
                    "Unable to hash API key", e
            );
        }
    }

    private static class RateState {
        private long lastRequestNanos;
        private boolean initialized;
    }
}