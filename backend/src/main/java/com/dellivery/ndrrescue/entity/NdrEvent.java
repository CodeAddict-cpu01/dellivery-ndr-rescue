package com.dellivery.ndrrescue.entity;

import com.dellivery.ndrrescue.enums.EventSource;
import com.dellivery.ndrrescue.enums.NdrStatus;

import jakarta.persistence.*;

import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Entity
@Table(
    name = "ndr_events",
    uniqueConstraints = {
        @UniqueConstraint(
            name = "uk_ndr_external_event",
            columnNames = {
                "shipment_id",
                "external_event_id"
            }
        )
    }
)
@Getter
@Setter
@NoArgsConstructor
public class NdrEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "shipment_id", nullable = false)
    private Shipment shipment;

    @Column(
        name = "external_event_id",
        nullable = false,
        length = 128
    )
    private String externalEventId;

    @Column(
        name = "reason_code",
        nullable = false,
        length = 80
    )
    private String reasonCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private NdrStatus status = NdrStatus.OPEN;

    @Column(name = "attempt_number")
    private Integer attemptNumber;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private EventSource source;

    @Column(name = "occurred_at")
    private LocalDateTime occurredAt;

    @Column(
        name = "received_at",
        nullable = false,
        updatable = false
    )
    private LocalDateTime receivedAt;

    @Column(name = "processed_at")
    private LocalDateTime processedAt;

    @PrePersist
    protected void onCreate() {
        if (receivedAt == null) {
            receivedAt = LocalDateTime.now(ZoneOffset.UTC);
        }
    }
}