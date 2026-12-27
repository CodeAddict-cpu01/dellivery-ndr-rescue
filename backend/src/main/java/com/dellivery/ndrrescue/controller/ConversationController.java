package com.dellivery.ndrrescue.controller;

import com.dellivery.ndrrescue.service.ConversationService;
import com.dellivery.ndrrescue.service.ConversationQueryService;
import com.dellivery.ndrrescue.service.TenantService;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/test/conversations")
@ConditionalOnProperty(
        name = "tms.test-enabled",
        havingValue = "true"
)
public class ConversationController {

    private final ConversationService conversationService;
    private final ConversationQueryService queryService;
    private final TenantService tenantService;

    public ConversationController(
            ConversationService conversationService,
            ConversationQueryService queryService,
            TenantService tenantService
    ) {
        this.conversationService = conversationService;
        this.queryService = queryService;
        this.tenantService = tenantService;
    }

    @PostMapping("/start/{ndrEventId}")
    public Map<String, Object> start(
            @PathVariable Long ndrEventId
    ) {

        Long tenantId = tenantService
                .registerDefaultTenant()
                .getId();

        String conversationId =
                conversationService.startConversation(
                        tenantId,
                        ndrEventId
                );

        return queryService.getConversation(
                tenantId,
                conversationId
        );
    }

    @GetMapping("/{conversationId}")
    public Map<String, Object> getConversation(
            @PathVariable String conversationId
    ) {

        Long tenantId = tenantService
                .registerDefaultTenant()
                .getId();

        return queryService.getConversation(
                tenantId,
                conversationId
        );
    }
}