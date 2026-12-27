package com.dellivery.ndrrescue.service;

import com.dellivery.ndrrescue.client.TmsClient;
import com.dellivery.ndrrescue.entity.Tenant;
import com.dellivery.ndrrescue.enums.EventSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class NdrPollingService {

    private static final Logger log =
            LoggerFactory.getLogger(NdrPollingService.class);

    private final TmsClient tmsClient;
    private final TenantService tenantService;
    private final NdrIngestionService ingestionService;

    private final AtomicBoolean polling =
            new AtomicBoolean(false);

    public NdrPollingService(
            TmsClient tmsClient,
            TenantService tenantService,
            NdrIngestionService ingestionService
    ) {

        this.tmsClient = tmsClient;
        this.tenantService = tenantService;
        this.ingestionService = ingestionService;
    }

    public Map<String, Object> pollDefaultTenant(
            boolean firstPageOnly
    ) {

        if (!polling.compareAndSet(false, true)) {

            return Map.of(
                    "status", "skipped",
                    "message", "Polling already running"
            );
        }

        try {

            Tenant tenant = tenantService.registerDefaultTenant();

            String apiKey = tenantService.getApiKey(tenant);

            List<Map<String, Object>> events;

            if (firstPageOnly) {

                Map<String, Object> response =
                        tmsClient.getNdrEvents(
                                apiKey, "open", 1
                        );

                events = extractEvents(response);

            } else {

                events = tmsClient.getAllNdrEvents(
                        apiKey, "open"
                );
            }

            int processed = 0;
            int failed = 0;

            for (Map<String, Object> event : events) {

                try {

                    ingestionService.ingest(
                            tenant.getId(),
                            event,
                            EventSource.POLLING
                    );

                    processed++;

                } catch (RuntimeException e) {

                    failed++;

                    log.warn(
                            "NDR ingestion failed: {}",
                            e.getClass().getSimpleName()
                    );
                }
            }

            log.info(
                    "Polling completed: received={}, processed={}, failed={}",
                    events.size(),
                    processed,
                    failed
            );

            return Map.of(
                    "status", failed == 0
                            ? "success"
                            : "partial_success",
                    "tenant_id", tenant.getId(),
                    "received", events.size(),
                    "processed", processed,
                    "failed", failed
            );

        } finally {

            polling.set(false);
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> extractEvents(
            Map<String, Object> response
    ) {

        Object data = response.get("data");

        if (!(data instanceof List<?>)) {

            throw new IllegalStateException(
                    "Invalid TMS event response"
            );
        }

        return (List<Map<String, Object>>) data;
    }
}