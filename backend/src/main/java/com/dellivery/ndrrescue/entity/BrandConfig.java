package com.dellivery.ndrrescue.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.List;

@Entity
@Table(
    name = "brand_configs",
    uniqueConstraints = @UniqueConstraint(
        name = "uk_tenant_brand",
        columnNames = {"tenant_id", "brand_name"}
    )
)
@Getter
@Setter
@NoArgsConstructor
public class BrandConfig extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @Column(name = "brand_name", nullable = false, length = 150)
    private String brandName;

    @Column(nullable = false, length = 30)
    private String tone = "FRIENDLY";

    @Column(name = "default_language", nullable = false, length = 15)
    private String defaultLanguage = "en";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "supported_languages", columnDefinition = "JSON")
    private List<String> supportedLanguages =
            List.of("en", "hi", "hinglish", "ta");

    @Column(name = "custom_instructions", columnDefinition = "TEXT")
    private String customInstructions;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "allowed_actions", columnDefinition = "JSON")
    private List<String> allowedActions = List.of(
            "REATTEMPT",
            "ADDRESS_UPDATE",
            "PREPAID_CONVERSION",
            "RTO_CONFIRMATION",
            "OPT_OUT"
    );

    @Column(name = "reminder_delay_minutes", nullable = false)
    private int reminderDelayMinutes = 30;

    @Column(name = "escalation_delay_minutes", nullable = false)
    private int escalationDelayMinutes = 30;

    @Column(nullable = false)
    private boolean active = true;
}