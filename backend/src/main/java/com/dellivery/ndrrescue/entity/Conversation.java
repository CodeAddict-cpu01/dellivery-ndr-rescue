package com.dellivery.ndrrescue.entity;

import com.dellivery.ndrrescue.enums.ConversationState;
import com.dellivery.ndrrescue.enums.ConversationOutcome;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "conversations")
@Getter
@Setter
@NoArgsConstructor
public class Conversation extends BaseEntity {

    @Id
    @Column(length = 36, columnDefinition = "CHAR(36)")
    private String id = UUID.randomUUID().toString();

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
        name = "ndr_event_id",
        nullable = false,
        unique = true
    )
    private NdrEvent ndrEvent;

    @Column(nullable = false, length = 15)
    private String language = "en";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private ConversationState state = ConversationState.NEW;

    @Enumerated(EnumType.STRING)
    @Column(length = 50)
    private ConversationOutcome outcome;

    @Column(name = "human_takeover", nullable = false)
    private boolean humanTakeover = false;

    @Column(name = "assigned_operator", length = 100)
    private String assignedOperator;

    @Column(name = "reminder_count", nullable = false)
    private int reminderCount = 0;

    @Column(name = "reminder_at")
    private LocalDateTime reminderAt;

    @Column(name = "last_message_at")
    private LocalDateTime lastMessageAt;

    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;

    @Column(name = "input_tokens", nullable = false)
    private long inputTokens = 0;

    @Column(name = "output_tokens", nullable = false)
    private long outputTokens = 0;

    @Column(
        name = "estimated_cost_inr",
        nullable = false,
        precision = 12,
        scale = 6
    )
    private BigDecimal estimatedCostInr = BigDecimal.ZERO;

    @Version
    @Column(nullable = false)
    private Long version;
    @Column(name = "encrypted_context", columnDefinition = "MEDIUMTEXT")
    private String encryptedContext;}