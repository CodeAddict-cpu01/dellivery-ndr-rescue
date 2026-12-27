package com.dellivery.ndrrescue.service;

import com.dellivery.ndrrescue.repository.ConversationRepository;
import com.dellivery.ndrrescue.safety.EncryptionService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

@Service
public class CustomerChatService {
    private final JdbcTemplate jdbc;
    private final ConversationRepository conversations;
    private final CustomerMessageService customerMessages;
    private final EncryptionService encryption;

    private record Session(String conversationId, Long tenantId) {}

    public CustomerChatService(JdbcTemplate jdbc, ConversationRepository conversations,
                               CustomerMessageService customerMessages, EncryptionService encryption) {
        this.jdbc = jdbc;
        this.conversations = conversations;
        this.customerMessages = customerMessages;
        this.encryption = encryption;
    }

    // This method is called only after the protected operator endpoint authenticated.
    public String issue(Long tenantId, String conversationId) {
        if (conversations.findByIdAndNdrEventShipmentTenantId(conversationId,tenantId).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Conversation not found");
        }
        String candidate=UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO customer_chat_sessions(session_id,conversation_id,tenant_id,expires_at)
                VALUES (?,?,?,DATE_ADD(UTC_TIMESTAMP(6), INTERVAL 7 DAY))
                ON DUPLICATE KEY UPDATE session_id=IF(expires_at<UTC_TIMESTAMP(6),VALUES(session_id),session_id),
                    expires_at=DATE_ADD(UTC_TIMESTAMP(6), INTERVAL 7 DAY)
                """,candidate,conversationId,tenantId);
        return jdbc.queryForObject("""
                SELECT session_id FROM customer_chat_sessions
                WHERE conversation_id=? AND tenant_id=?
                """,String.class,conversationId,tenantId);
    }

    // Explicit operator access for a human handoff; ordinary logs and the list remain masked.
    public Map<String,Object> privateTranscript(Long tenantId, String conversationId) {
        if (conversations.findByIdAndNdrEventShipmentTenantId(conversationId,tenantId).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Conversation not found");
        }
        jdbc.update("""
                INSERT INTO audit_logs(tenant_id,conversation_id,actor,action,entity_type,entity_id,created_at)
                VALUES (?,?,'OPERATOR','PRIVATE_TRANSCRIPT_VIEWED','CONVERSATION',?,UTC_TIMESTAMP(6))
                """,tenantId,conversationId,conversationId);
        return view(new Session(conversationId,tenantId));
    }

    public Map<String,Object> get(String token) {
        Session session=require(token);
        return view(session);
    }

    public Map<String,Object> send(String token, String text) {
        Session session=require(token);
        if (text==null || text.isBlank() || text.length()>4000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid message");
        }
        customerMessages.process(session.tenantId(),session.conversationId(),text);
        // Production-style channel: pending operations finish via the normal scheduler.
        return view(session);
    }

    private Session require(String token) {
        try {
            if (token==null || !UUID.fromString(token).toString().equalsIgnoreCase(token)) throw new IllegalArgumentException();
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid or expired chat link");
        }
        return jdbc.query("""
                SELECT cs.conversation_id,cs.tenant_id
                FROM customer_chat_sessions cs JOIN tenants t ON t.id=cs.tenant_id
                WHERE cs.session_id=? AND cs.expires_at>=UTC_TIMESTAMP(6) AND t.active=TRUE
                """,(rs,n)->new Session(rs.getString("conversation_id"),rs.getLong("tenant_id")),token)
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,"Invalid or expired chat link"));
    }

    private Map<String,Object> view(Session session) {
        Map<String,Object> header=jdbc.queryForList("""
                SELECT s.awb,s.brand,s.opted_out,c.state,c.outcome,c.language,c.human_takeover
                FROM conversations c JOIN ndr_events n ON n.id=c.ndr_event_id
                JOIN shipments s ON s.id=n.shipment_id
                WHERE c.id=? AND s.tenant_id=?
                """,session.conversationId(),session.tenantId()).stream().findFirst()
                .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Conversation not found"));

        List<Map<String,Object>> turns=jdbc.query("""
                SELECT id,sender,masked_text,encrypted_text,created_at FROM messages
                WHERE conversation_id=? AND sender IN ('AGENT','HUMAN','CUSTOMER')
                ORDER BY created_at,id
                """,(rs,n)->{
            Map<String,Object> result=new LinkedHashMap<>();
            result.put("id",rs.getLong("id"));
            result.put("sender",rs.getString("sender"));
            String privateText=rs.getString("encrypted_text");
            result.put("text",privateText==null ? rs.getString("masked_text") : encryption.decrypt(privateText));
            // MySQL DATETIME is stored as UTC wall time. Never let the JDBC/JVM zone shift it.
            var createdAt = rs.getObject("created_at", java.time.LocalDateTime.class);
            result.put("created_at",createdAt == null ? null : createdAt.atOffset(java.time.ZoneOffset.UTC).toString());
            return result;
        },session.conversationId());
        Map<String,Object> response=new LinkedHashMap<>(header);
        response.put("messages",turns);
        return response;
    }
}