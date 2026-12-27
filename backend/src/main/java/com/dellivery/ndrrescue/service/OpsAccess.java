package com.dellivery.ndrrescue.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Component
public class OpsAccess {
    private final byte[] expected;

    public OpsAccess(@Value("${ops.access-token:}") String token) {
        expected = (token == null ? "" : token).getBytes(StandardCharsets.UTF_8);
    }

    public void require(String provided) {
        if (expected.length < 16) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Ops access is not configured");
        }
        byte[] actual = (provided == null ? "" : provided).getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expected, actual)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Operator access required");
        }
    }
}