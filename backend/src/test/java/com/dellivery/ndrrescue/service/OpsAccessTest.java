package com.dellivery.ndrrescue.service;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class OpsAccessTest {
    private final String token="a-long-local-test-token-32-characters";
    @Test void allowsConfiguredToken(){assertDoesNotThrow(()->new OpsAccess(token).require(token));}
    @Test void rejectsMissingAndWrongTokens(){
        OpsAccess access=new OpsAccess(token);
        assertEquals(401,assertThrows(ResponseStatusException.class,()->access.require(null)).getStatusCode().value());
        assertEquals(401,assertThrows(ResponseStatusException.class,()->access.require("wrong")).getStatusCode().value());
    }
    @Test void failsClosedIfNoAccessTokenConfigured(){
        assertEquals(503,assertThrows(ResponseStatusException.class,()->new OpsAccess("").require("")).getStatusCode().value());
    }
}