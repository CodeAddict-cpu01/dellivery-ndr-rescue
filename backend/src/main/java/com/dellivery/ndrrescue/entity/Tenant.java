package com.dellivery.ndrrescue.entity;

import jakarta.persistence.*;

import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "tenants")
@Getter
@Setter
@NoArgsConstructor
public class Tenant extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(
        name = "external_tenant_id",
        nullable = false,
        unique = true,
        length = 128
    )
    private String externalTenantId;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(
        name = "encrypted_api_key",
        nullable = false,
        columnDefinition = "TEXT"
    )
    private String encryptedApiKey;

    @Column(nullable = false)
    private boolean active = true;
}