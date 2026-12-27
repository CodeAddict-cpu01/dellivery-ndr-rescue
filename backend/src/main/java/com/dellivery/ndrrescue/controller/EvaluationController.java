package com.dellivery.ndrrescue.controller;

import com.dellivery.ndrrescue.service.EvaluationConversationService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.NoSuchElementException;

@RestController
@RequestMapping("/api/eval/conversations")
@ConditionalOnProperty(name = "eval.enabled", havingValue = "true")
public class EvaluationController {
    private final EvaluationConversationService evaluator;

    public EvaluationController(EvaluationConversationService evaluator) {
        this.evaluator = evaluator;
    }

    public record StartRequest(String awb, String tms_api_key) {
        @Override public String toString() { return "StartRequest[REDACTED]"; }
    }
    public record CustomerRequest(String text) {
        @Override public String toString() { return "CustomerRequest[REDACTED]"; }
    }

    @PostMapping
    public Map<String, Object> start(@RequestBody StartRequest request) {
        return evaluator.start(request.awb(), request.tms_api_key());
    }

    @PostMapping("/{id}/messages")
    public Map<String, Object> message(@PathVariable("id") String id,
                                       @RequestBody CustomerRequest request) {
        return evaluator.receive(id, request.text());
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<Map<String, String>> notFound() {
        return ResponseEntity.status(404).body(Map.of("error", "Conversation or shipment not found"));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> invalid() {
        return ResponseEntity.badRequest().body(Map.of("error", "Invalid evaluation request"));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> conflict() {
        return ResponseEntity.status(409).body(Map.of("error", "Shipment or conversation not eligible"));
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<Map<String, String>> unavailable() {
        return ResponseEntity.status(503).body(Map.of("error", "Evaluation temporarily unavailable"));
    }
}