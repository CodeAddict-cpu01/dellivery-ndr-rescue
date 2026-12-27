package com.dellivery.ndrrescue.controller;

import com.dellivery.ndrrescue.service.OpsQueryService;
import com.dellivery.ndrrescue.service.TenantService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/reviewer")
public class ReviewerController {
    private static final List<String> METRICS = List.of(
            "total_ndrs", "contacted", "resolved", "rescue_actions",
            "human_queue", "pending_writebacks", "rescue_percentage",
            "median_resolution_minutes");
    private final TenantService tenants;
    private final OpsQueryService queries;
    private final boolean enabled;

    public ReviewerController(TenantService tenants, OpsQueryService queries,
                              @Value("${REVIEWER_ENABLED:false}") boolean enabled) {
        this.tenants = tenants;
        this.queries = queries;
        this.enabled = enabled;
    }

    @GetMapping("/summary")
    public ResponseEntity<Map<String,Object>> summary() {
        if (!enabled) {
            return ResponseEntity.status(404).header("Cache-Control","no-store").build();
        }
        try {
            Long tenantId = tenants.findDefaultReviewerTenantId();
            if (tenantId == null || tenantId <= 0) return unavailable();
            return ResponseEntity.ok().header("Cache-Control","no-store")
                    .body(Map.of("mode","SANDBOX_READ_ONLY",
                            "metrics",safeMetrics(queries.reviewerMetrics(tenantId))));
        } catch (RuntimeException ex) {
            return unavailable();
        }
    }

    private ResponseEntity<Map<String,Object>> unavailable() {
        return ResponseEntity.status(503).header("Cache-Control","no-store")
                .body(Map.of("error","Reviewer summary is temporarily unavailable"));
    }

    static Map<String,Object> safeMetrics(Map<String,Object> input) {
        Map<String,Object> result = new LinkedHashMap<>();
        for (String key : METRICS) {
            Object value = input.get(key);
            // Only known numeric aggregate fields may leave the service.
            result.put(key, value instanceof Number ? value : null);
        }
        return result;
    }
}