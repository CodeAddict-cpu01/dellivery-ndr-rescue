package com.dellivery.ndrrescue.entity;

import com.dellivery.ndrrescue.enums.OperationType;
import com.dellivery.ndrrescue.enums.OperationStatus;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "writeback_operations")
@Getter
@Setter
@NoArgsConstructor
public class WritebackOperation extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "conversation_id", nullable = false)
    private Conversation conversation;

    @Enumerated(EnumType.STRING)
    @Column(
        name = "operation_type",
        nullable = false,
        length = 50
    )
    private OperationType operationType;

    @Column(
        name = "idempotency_key",
        nullable = false,
        unique = true,
        length = 128,
        updatable = false
    )
    private String idempotencyKey =
            UUID.randomUUID().toString();

    @Column(
        name = "encrypted_request_payload",
        nullable = false,
        columnDefinition = "MEDIUMTEXT"
    )
    private String encryptedRequestPayload;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(
        name = "response_payload",
        columnDefinition = "JSON"
    )
    private Map<String, Object> responsePayload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private OperationStatus status = OperationStatus.PENDING;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount = 0;

    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts = 5;

    @Column(name = "last_http_status")
    private Integer lastHttpStatus;

    @Column(name = "last_error", length = 500)
    private String lastError;

    @Column(name = "next_retry_at")
    private LocalDateTime nextRetryAt;

    @Column(name = "lease_until")
    private LocalDateTime leaseUntil;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Version
    @Column(nullable = false)
    private Long version;
}