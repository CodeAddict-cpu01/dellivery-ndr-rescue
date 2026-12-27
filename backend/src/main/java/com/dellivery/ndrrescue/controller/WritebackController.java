package com.dellivery.ndrrescue.controller;
import com.dellivery.ndrrescue.service.WritebackExecutionService;
import com.dellivery.ndrrescue.service.TenantService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
@RestController
@RequestMapping("/api/test/writeback")
@ConditionalOnProperty(
        name = "tms.test-enabled",
        havingValue = "true"
)
public class WritebackController {
    private final WritebackExecutionService execution;
    private final TenantService tenantService;
    public WritebackController(
            WritebackExecutionService execution,
            TenantService tenantService
    ) {
        this.execution = execution;
        this.tenantService = tenantService;
    }
    @PostMapping("/{operationId}/execute")
    public Map<String, Object> execute(
            @PathVariable Long operationId
    ) {
        Long tenantId = tenantService
                .registerDefaultTenant().getId();
        String status = execution.execute(
                tenantId, operationId);
        return Map.of(
                "operation_id", operationId,
                "status", status
        );
    }
}