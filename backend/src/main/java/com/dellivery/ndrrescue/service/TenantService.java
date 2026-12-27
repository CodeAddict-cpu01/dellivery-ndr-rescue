package com.dellivery.ndrrescue.service;

import com.dellivery.ndrrescue.entity.Tenant;
import com.dellivery.ndrrescue.repository.TenantRepository;
import com.dellivery.ndrrescue.safety.EncryptionService;
import com.dellivery.ndrrescue.client.TmsClient;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

@Service
public class TenantService {

    private final TenantRepository tenantRepository;
    private final EncryptionService encryptionService;
    private final TmsClient tmsClient;

    public TenantService(
            TenantRepository tenantRepository,
            EncryptionService encryptionService,
            TmsClient tmsClient
    ) {
        this.tenantRepository = tenantRepository;
        this.encryptionService = encryptionService;
        this.tmsClient = tmsClient;
    }

    @Transactional
    public Tenant registerTenant(String apiKey) {

        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException(
                    "TMS API key is required"
            );
        }

        String tenantIdentifier = fingerprint(apiKey);

        return tenantRepository
                .findByExternalTenantId(tenantIdentifier)
                .orElseGet(() -> {

                    // Validate credentials before registration.
                    tmsClient.getNdrEvents(apiKey, "open", 1);

                    Tenant tenant = new Tenant();

                    tenant.setExternalTenantId(tenantIdentifier);

                    tenant.setName(
                            "TMS Tenant " +
                            tenantIdentifier.substring(0, 8)
                    );

                    tenant.setEncryptedApiKey(
                            encryptionService.encrypt(apiKey)
                    );

                    tenant.setActive(true);

                    return tenantRepository.save(tenant);
                });
    }

    /**
     * Internal evaluator registration only. Caller has already authenticated the key
     * with a successful targeted NDR lookup. Reuse an existing tenant for the same key.
     */
    @Transactional
    public Tenant registerEvaluationTenant(String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("TMS API key is required");
        }
        String tenantIdentifier = fingerprint(apiKey);
        return tenantRepository.findByExternalTenantId(tenantIdentifier)
                .orElseGet(() -> {
                    Tenant tenant = new Tenant();
                    tenant.setExternalTenantId(tenantIdentifier);
                    tenant.setName("Eval tenant " + tenantIdentifier.substring(0, 8));
                    tenant.setEncryptedApiKey(encryptionService.encrypt(apiKey));
                    tenant.setActive(true);
                    return tenantRepository.save(tenant);
                });
    }

    public Tenant registerDefaultTenant() {

        return registerTenant(tmsClient.defaultApiKey());
    }

    @Transactional(readOnly = true)
    public Tenant getTenant(Long tenantId) {

        return tenantRepository.findById(tenantId)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Tenant not found"
                        )
                );
    }

    @Transactional(readOnly = true)
    public List<Tenant> getActiveTenants() {

        return tenantRepository.findByActiveTrue().stream()
                .filter(t -> t.getName() == null || !t.getName().startsWith("Eval tenant "))
                .toList();
    }

    public String getApiKey(Tenant tenant) {

        if (!tenant.isActive()) {
            throw new IllegalStateException(
                    "Tenant is inactive"
            );
        }

        return encryptionService.decrypt(
                tenant.getEncryptedApiKey()
        );
    }

    // Read-only lookup for the explicitly enabled sandbox reviewer view.
    @Transactional(readOnly = true)
    public Long findDefaultReviewerTenantId() {
        return tenantRepository.findByExternalTenantId(fingerprint(tmsClient.defaultApiKey()))
                .filter(Tenant::isActive)
                .map(Tenant::getId)
                .orElse(null);
    }

    private String fingerprint(String apiKey) {

        try {

            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            byte[] hash = digest.digest(
                    apiKey.getBytes(StandardCharsets.UTF_8)
            );

            return HexFormat.of().formatHex(hash);

        } catch (Exception e) {

            throw new IllegalStateException(
                    "Tenant identification failed"
            );
        }
    }
}