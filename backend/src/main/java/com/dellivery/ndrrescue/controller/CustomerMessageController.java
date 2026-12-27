package com.dellivery.ndrrescue.controller;
import com.dellivery.ndrrescue.service.CustomerMessageService;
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
public class CustomerMessageController {
    private final CustomerMessageService messageService;
    private final ConversationQueryService queryService;
    private final TenantService tenantService;
    public CustomerMessageController(
            CustomerMessageService messageService,
            ConversationQueryService queryService,
            TenantService tenantService
    ) {
        this.messageService = messageService;
        this.queryService = queryService;
        this.tenantService = tenantService;
    }
    @PostMapping("/{conversationId}/messages")
    public Map<String, Object> sendMessage(
            @PathVariable String conversationId,
            @RequestBody Map<String, String> request
    ) {
        Long tenantId = tenantService
                .registerDefaultTenant()
                .getId();
        messageService.process(
                tenantId,
                conversationId,
                request.get("text")
        );
        return queryService.getConversation(
                tenantId,
                conversationId
        );
    }
}