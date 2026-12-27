package com.dellivery.ndrrescue.scheduler;
import com.dellivery.ndrrescue.service.WritebackExecutionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.util.List;
@Component
@ConditionalOnProperty(
        name = "writeback.scheduler.enabled",
        havingValue = "true"
)
public class WritebackScheduler {
    private static final Logger log =
            LoggerFactory.getLogger(
                    WritebackScheduler.class);
    private final JdbcTemplate jdbc;
    private final WritebackExecutionService execution;
    public WritebackScheduler(
            JdbcTemplate jdbc,
            WritebackExecutionService execution
    ) {
        this.jdbc = jdbc;
        this.execution = execution;
    }
    private record PendingOperation(
            Long operationId,
            Long tenantId
    ) {}
    @Scheduled(
        fixedDelayString =
            "${writeback.scheduler.interval-ms:5000}",
        initialDelayString =
            "${writeback.scheduler.initial-delay-ms:5000}"
    )
    public void processPendingOperations() {
        try {
            List<PendingOperation> pending = jdbc.query(
                """
                SELECT
                    w.id AS operation_id,
                    s.tenant_id
                FROM writeback_operations w
                JOIN conversations c
                    ON c.id = w.conversation_id
                JOIN ndr_events n
                    ON n.id = c.ndr_event_id
                JOIN shipments s
                    ON s.id = n.shipment_id
                JOIN tenants t
                    ON t.id = s.tenant_id
                WHERE w.status IN (
                    'PENDING', 'RETRY_PENDING'
                )
                AND t.active = TRUE
                AND (
                    w.next_retry_at IS NULL
                    OR w.next_retry_at <= UTC_TIMESTAMP(6)
                )
                ORDER BY CASE WHEN w.operation_type = 'OPT_OUT' THEN 0 ELSE 1 END,
                         w.created_at
                LIMIT 20
                """,
                (rs, rowNum) -> new PendingOperation(
                    rs.getLong("operation_id"),
                    rs.getLong("tenant_id")
                )
            );
            for (PendingOperation operation : pending) {
                try {
                    String status = execution.execute(
                        operation.tenantId(),
                        operation.operationId()
                    );
                    log.info(
                        "Writeback operation {} status: {}",
                        operation.operationId(),
                        status
                    );
                } catch (RuntimeException ex) {
                    log.warn(
                        "Writeback operation {} failed: {}",
                        operation.operationId(),
                        ex.getClass().getSimpleName()
                    );
                }
            }
        } catch (RuntimeException ex) {
            log.warn(
                "Writeback scheduler error: {}",
                ex.getClass().getSimpleName()
            );
        }
    }
}