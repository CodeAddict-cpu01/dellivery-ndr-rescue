package com.dellivery.ndrrescue.entity;

import jakarta.persistence.*;

import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(
    name = "shipments",
    uniqueConstraints = {
        @UniqueConstraint(
            name = "uk_shipment_tenant_awb",
            columnNames = {"tenant_id", "awb"}
        )
    }
)
@Getter
@Setter
@NoArgsConstructor
public class Shipment extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @Column(nullable = false, length = 100)
    private String awb;

    @Column(length = 150)
    private String brand;

    @Column(nullable = false, length = 50)
    private String status;

    @Column(name = "payment_mode", length = 30)
    private String paymentMode;

    @Column(
        name = "cod_amount",
        precision = 12,
        scale = 2
    )
    private BigDecimal codAmount;

    @Column(name = "preferred_language", length = 15)
    private String preferredLanguage;

    @Column(length = 10)
    private String pincode;

    @Column(name = "opted_out", nullable = false)
    private boolean optedOut = false;

    @Column(name = "next_attempt_date")
    private LocalDate nextAttemptDate;

    @Column(name = "next_attempt_slot", length = 30)
    private String nextAttemptSlot;
}