package com.dellivery.ndrrescue.controller;

import com.dellivery.ndrrescue.service.*;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

@RestController
@RequestMapping("/api/ops")
public class OpsController {
    private final OpsAccess access;
    private final TenantService tenants;
    private final ConversationService conversations;
    private final OpsQueryService queries;
    private final OpsActionService actions;
    private final CustomerChatService chat;

    public OpsController(OpsAccess access,TenantService tenants,ConversationService conversations,
                         OpsQueryService queries,OpsActionService actions,CustomerChatService chat) {
        this.access=access; this.tenants=tenants; this.conversations=conversations;
        this.queries=queries; this.actions=actions; this.chat=chat;
    }

    private Long tenant(String token,HttpServletResponse response) {
        response.setHeader("Cache-Control","no-store");
        access.require(token);
        return tenants.registerDefaultTenant().getId();
    }

    @GetMapping("/dashboard")
    public Map<String,Object> dashboard(
            @RequestHeader(value="X-Ops-Token",required=false) String token,
            @RequestParam(value="search",defaultValue="") String search,
            @RequestParam(value="brand",defaultValue="") String brand,
            @RequestParam(value="reason",defaultValue="") String reason,
            @RequestParam(value="state",defaultValue="") String state,
            @RequestParam(value="page",defaultValue="1") int page,
            @RequestParam(value="size",defaultValue="25") int size,
            HttpServletResponse response) {
        return queries.dashboard(tenant(token,response),search,brand,reason,state,page,size);
    }

    @GetMapping("/ndrs/{id}")
    public Map<String,Object> detail(@RequestHeader(value="X-Ops-Token",required=false) String token,
                                     @PathVariable("id") Long id,HttpServletResponse response) {
        return queries.detail(tenant(token,response),id);
    }

    @GetMapping("/ndrs/{id}/tms-timeline")
    public Map<String,Object> remote(@RequestHeader(value="X-Ops-Token",required=false) String token,
                                     @PathVariable("id") Long id,HttpServletResponse response) {
        return Map.of("timeline",queries.remoteTimeline(tenant(token,response),id));
    }

    @PostMapping("/ndrs/{id}/start")
    public Map<String,Object> start(@RequestHeader(value="X-Ops-Token",required=false) String token,
                                    @PathVariable("id") Long id,HttpServletResponse response) {
        Long tenantId=tenant(token,response);
        String conversationId=conversations.startConversation(tenantId,id);
        return Map.of("conversation_id",conversationId,"chat_token",chat.issue(tenantId,conversationId));
    }

    @PostMapping("/conversations/{id}/chat-link")
    public Map<String,Object> link(@RequestHeader(value="X-Ops-Token",required=false) String token,
                                   @PathVariable("id") String id,HttpServletResponse response) {
        return Map.of("chat_token",chat.issue(tenant(token,response),id));
    }

    @GetMapping("/conversations/{id}/private-transcript")
    public Map<String,Object> privateTranscript(@RequestHeader(value="X-Ops-Token",required=false) String token,
                                                @PathVariable("id") String id,HttpServletResponse response) {
        return chat.privateTranscript(tenant(token,response),id);
    }

    @PostMapping("/conversations/{id}/takeover")
    public Map<String,Object> takeover(@RequestHeader(value="X-Ops-Token",required=false) String token,
                                       @PathVariable("id") String id,HttpServletResponse response) {
        actions.takeover(tenant(token,response),id);
        return Map.of("status","HUMAN_TAKEOVER");
    }

    public record ReplyRequest(String text) {
        @Override public String toString(){return "ReplyRequest[REDACTED]";}
    }

    @PostMapping("/conversations/{id}/human-message")
    public Map<String,Object> send(@RequestHeader(value="X-Ops-Token",required=false) String token,
                                   @PathVariable("id") String id,@RequestBody ReplyRequest body,
                                   HttpServletResponse response) {
        actions.send(tenant(token,response),id,body.text());
        return Map.of("status","SAVED");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String,String>> status(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode()).header("Cache-Control","no-store")
                .body(Map.of("error",ex.getReason()==null?"Request rejected":ex.getReason()));
    }
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String,String>> invalid() {
        return ResponseEntity.badRequest().body(Map.of("error","Invalid operator request"));
    }
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String,String>> conflict() {
        return ResponseEntity.status(409).body(Map.of("error","Shipment or conversation no longer eligible"));
    }
    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<Map<String,String>> unavailable() {
        return ResponseEntity.status(503).body(Map.of("error","Operation temporarily unavailable; please retry"));
    }
}