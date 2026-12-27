package com.dellivery.ndrrescue.controller;

import com.dellivery.ndrrescue.service.EvaluationConversationService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EvaluationControllerContractTest {
    @Test
    void routesMatchEvaluatorContractAndAreFlagGated() throws Exception {
        assertArrayEquals(new String[]{"/api/eval/conversations"},
                EvaluationController.class.getAnnotation(RequestMapping.class).value());
        assertNotNull(EvaluationController.class.getMethod("start",
                EvaluationController.StartRequest.class).getAnnotation(PostMapping.class));
        assertArrayEquals(new String[]{"/{id}/messages"},
                EvaluationController.class.getMethod("message", String.class,
                        EvaluationController.CustomerRequest.class).getAnnotation(PostMapping.class).value());
        var flag = EvaluationController.class.getAnnotation(ConditionalOnProperty.class);
        assertArrayEquals(new String[]{"eval.enabled"}, flag.name());
        assertEquals("true", flag.havingValue());
        assertFalse(flag.matchIfMissing());
    }
    @Test
    void startUsesSuppliedSandboxKeyAndExactResponseShape() {
        var service = mock(EvaluationConversationService.class);
        var controller = new EvaluationController(service);
        Map<String, Object> expected = Map.of("conversation_id", "session-id",
                "messages", List.of(Map.of("text", "Hello")));
        when(service.start("TEST-AWB", "test-key")).thenReturn(expected);
        var req = new EvaluationController.StartRequest("TEST-AWB", "test-key");
        assertEquals(expected, controller.start(req));
        assertFalse(req.toString().contains("test-key"));
        verify(service).start("TEST-AWB", "test-key");
    }
    @Test
    void messageReturnsOnlyAgentResponseWrapper() {
        var service = mock(EvaluationConversationService.class);
        var controller = new EvaluationController(service);
        Map<String, Object> expected = Map.of("messages", List.of(Map.of("text", "Confirmed")));
        when(service.receive("session-id", "Yes")).thenReturn(expected);
        assertEquals(expected, controller.message("session-id", new EvaluationController.CustomerRequest("Yes")));
        verify(service).receive("session-id", "Yes");
    }
}