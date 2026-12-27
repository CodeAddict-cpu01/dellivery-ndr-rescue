package com.dellivery.ndrrescue.entity;

import com.dellivery.ndrrescue.enums.MessageSender;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Entity
@Table(name = "messages")
@Getter
@Setter
@NoArgsConstructor
public class Message {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "conversation_id", nullable = false)
    private Conversation conversation;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MessageSender sender;

    @Column(
        name = "masked_text",
        nullable = false,
        columnDefinition = "TEXT"
    )
    private String maskedText;

    // Private customer-facing content, never serialized in an ordinary ops view.
    @com.fasterxml.jackson.annotation.JsonIgnore
    @Column(name = "encrypted_text", columnDefinition = "MEDIUMTEXT")
    private String encryptedText;

    @Column(name = "detected_language", length = 15)
    private String detectedLanguage;

    @Column(name = "detected_intent", length = 50)
    private String detectedIntent;

    @Column(
        name = "created_at",
        nullable = false,
        updatable = false
    )
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now(ZoneOffset.UTC);
        }
    }
}