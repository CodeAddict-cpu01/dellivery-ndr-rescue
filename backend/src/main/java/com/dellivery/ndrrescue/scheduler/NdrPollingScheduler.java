package com.dellivery.ndrrescue.scheduler;

import com.dellivery.ndrrescue.service.NdrPollingService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        name = "ndr.polling.enabled",
        havingValue = "true"
)
public class NdrPollingScheduler {

    private static final Logger log =
            LoggerFactory.getLogger(NdrPollingScheduler.class);

    private final NdrPollingService pollingService;

    public NdrPollingScheduler(
            NdrPollingService pollingService
    ) {

        this.pollingService = pollingService;
    }

    @Scheduled(
        fixedDelayString = "${ndr.polling.interval-ms:300000}",
        initialDelayString = "${ndr.polling.initial-delay-ms:10000}"
    )
    public void poll() {

        try {

            pollingService.pollDefaultTenant(false);

        } catch (RuntimeException e) {

            log.error(
                    "Scheduled polling failed: {}",
                    e.getClass().getSimpleName()
            );
        }
    }
}