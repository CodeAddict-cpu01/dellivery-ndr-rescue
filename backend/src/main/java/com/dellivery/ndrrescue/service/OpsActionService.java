package com.dellivery.ndrrescue.service;

import com.dellivery.ndrrescue.client.TmsClient;
import com.dellivery.ndrrescue.entity.*;
import com.dellivery.ndrrescue.enums.*;
import com.dellivery.ndrrescue.repository.MessageRepository;
import com.dellivery.ndrrescue.safety.EncryptionService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.util.Locale;

@Service
public class OpsActionService {
    private final EntityManager em;
    private final MessageRepository messages;
    private final EncryptionService encryption;
    private final ConversationMemoryService memory;
    private final TenantService tenants;
    private final TmsClient tms;
    private final JdbcTemplate jdbc;

    public OpsActionService(EntityManager em, MessageRepository messages, EncryptionService encryption,
                            ConversationMemoryService memory, TenantService tenants, TmsClient tms,
                            JdbcTemplate jdbc) {
        this.em=em; this.messages=messages; this.encryption=encryption; this.memory=memory;
        this.tenants=tenants; this.tms=tms; this.jdbc=jdbc;
    }

    @Transactional
    public void takeover(Long tenantId, String id) {
        Conversation c=locked(tenantId,id);
        Shipment s=c.getNdrEvent().getShipment();
        if (s.isOptedOut() || c.getState()==ConversationState.OPTED_OUT
                || c.getState()==ConversationState.RESOLVED || c.getState()==ConversationState.CLOSED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Closed or opted-out conversation");
        }
        // A write may have succeeded remotely even if its response was lost. Do not
        // cancel or overwrite a pending write while the worker is reconciling it.
        if(c.getState()==ConversationState.WRITEBACK_PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Wait for pending write-back verification");
        }
        if(c.isHumanTakeover()) return;
        c.setHumanTakeover(true);
        c.setState(ConversationState.HUMAN_TAKEOVER);
        c.setAssignedOperator("operator");
        c.setReminderAt(null);
        memory.clear(c);
        audit(tenantId,id,"HUMAN_TAKEOVER");
    }

    @Transactional
    public void send(Long tenantId, String id, String text) {
        if(text==null || text.isBlank() || text.length()>4000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid message");
        }
        String lower=text.toLowerCase(Locale.ROOT);
        if(lower.matches("(?s).*(?:we will refund|i will refund|guaranteed refund|guarantee a refund|you will get a refund|we will give you a discount|i will give you a discount).*")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unauthorized refund or discount promise");
        }
        Conversation c=locked(tenantId,id);
        Shipment s=c.getNdrEvent().getShipment();
        if(s.isOptedOut() || c.getState()!=ConversationState.HUMAN_TAKEOVER || !c.isHumanTakeover()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Human takeover is not active or customer opted out");
        }
        // Check communication permission at the transport system before sending.
        var remote=tms.getShipment(tenants.getApiKey(s.getTenant()),s.getAwb());
        if(!Boolean.FALSE.equals(remote.get("opted_out"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Customer communication permission unavailable");
        }
        Message m=new Message();
        m.setConversation(c);
        m.setSender(MessageSender.HUMAN);
        m.setMaskedText("[Human operator reply]");
        m.setEncryptedText(encryption.encrypt(text));
        m.setDetectedLanguage(c.getLanguage());
        messages.save(m);
        c.setLastMessageAt(LocalDateTime.now(ZoneOffset.UTC));
        audit(tenantId,id,"HUMAN_REPLY");
    }

    private Conversation locked(Long tenantId,String id) {
        Conversation c=em.find(Conversation.class,id,LockModeType.PESSIMISTIC_WRITE);
        if(c==null) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Conversation not found");
        Shipment s=c.getNdrEvent().getShipment();
        if(!s.getTenant().getId().equals(tenantId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Conversation not found");
        }
        em.lock(s,LockModeType.PESSIMISTIC_WRITE);
        em.refresh(s);
        return c;
    }

    private void audit(Long tenantId,String id,String action) {
        jdbc.update("""
                INSERT INTO audit_logs(tenant_id,conversation_id,actor,action,entity_type,entity_id,created_at)
                VALUES (?,?,'OPERATOR',?,'CONVERSATION',?,UTC_TIMESTAMP(6))
                """,tenantId,id,action,id);
    }
}