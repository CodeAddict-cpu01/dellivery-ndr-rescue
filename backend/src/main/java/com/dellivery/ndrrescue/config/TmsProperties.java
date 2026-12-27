package com.dellivery.ndrrescue.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "tms")
public record TmsProperties(
        String baseUrl,
        String apiKey,
        int rateLimit,
        int timeoutSeconds,
        int maxRetries,
        int pageSize
) {
    @Override
    public String toString() {
        return "TmsProperties[apiKey=REDACTED]";
    }
}