package com.dellivery.ndrrescue.controller;

import com.dellivery.ndrrescue.service.NdrPollingService;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/test/ndr")
@ConditionalOnProperty(
        name = "tms.test-enabled",
        havingValue = "true"
)
public class NdrPollingController {

    private final NdrPollingService pollingService;

    public NdrPollingController(
            NdrPollingService pollingService
    ) {

        this.pollingService = pollingService;
    }

    @PostMapping("/poll")
    public Map<String, Object> poll(
            @RequestParam(defaultValue = "true")
            boolean firstPageOnly
    ) {

        return pollingService.pollDefaultTenant(
                firstPageOnly
        );
    }
}