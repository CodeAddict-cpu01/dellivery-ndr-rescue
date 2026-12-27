package com.dellivery.ndrrescue.service;

import com.dellivery.ndrrescue.agent.CustomerInterpretation;
import com.dellivery.ndrrescue.client.TmsClient;
import com.dellivery.ndrrescue.entity.*;
import com.dellivery.ndrrescue.enums.*;
import com.dellivery.ndrrescue.repository.MessageRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.Set;

@Service
public class ReminderService {
    private final EntityManager em;
    private final MessageRepository messages;
    private final TenantService tenants;
    private final TmsClient tms;
    private final ConversationMemoryService memory;
    private final JdbcTemplate jdbc;
    private final int escalationDelay;

    private static final Set<ConversationState> WAITING=Set.of(
            ConversationState.AWAITING_RESPONSE,ConversationState.COLLECTING_DETAILS,
            ConversationState.AWAITING_CONFIRMATION);

    public ReminderService(EntityManager em, MessageRepository messages,TenantService tenants,
                           TmsClient tms,ConversationMemoryService memory,JdbcTemplate jdbc,
                           @Value("${reminders.escalation-delay-minutes:30}") int escalationDelay) {
        this.em=em; this.messages=messages; this.tenants=tenants; this.tms=tms;
        this.memory=memory; this.jdbc=jdbc; this.escalationDelay=Math.max(1,escalationDelay);
    }

    @Transactional
    public void process(String id) {
        Conversation c=em.find(Conversation.class,id,LockModeType.PESSIMISTIC_WRITE);
        if(c==null || c.isHumanTakeover() || !WAITING.contains(c.getState())) return;
        LocalDateTime now=LocalDateTime.now(ZoneOffset.UTC);
        if(c.getReminderAt()==null || c.getReminderAt().isAfter(now)) return;
        Shipment s=c.getNdrEvent().getShipment();
        em.lock(s,LockModeType.PESSIMISTIC_WRITE);
        em.refresh(s);
        if(s.isOptedOut() || !s.getTenant().isActive()){
            c.setReminderAt(null);
            return;
        }
        if(c.getReminderCount()>=1){
            Long inbound=jdbc.queryForObject("""
                    SELECT COUNT(*) FROM messages WHERE conversation_id=? AND sender='CUSTOMER'
                    """,Long.class,c.getId());
            c.setState(ConversationState.ESCALATED);
            c.setOutcome(inbound==null || inbound==0 ? noReplyOutcome() : ConversationOutcome.ESCALATED);
            c.setReminderAt(null);
            audit(c,s,"NO_REPLY_ESCALATED");
            return;
        }

        var remote=tms.getShipment(tenants.getApiKey(s.getTenant()),s.getAwb());
        if(Boolean.TRUE.equals(remote.get("opted_out"))){
            s.setOptedOut(true);
            c.setState(ConversationState.OPTED_OUT);
            c.setOutcome(ConversationOutcome.OPTED_OUT);
            c.setResolvedAt(now);
            c.setReminderAt(null);
            c.getNdrEvent().setStatus(NdrStatus.CLOSED);
            memory.clear(c);
            audit(c,s,"REMOTE_OPTOUT_OBSERVED");
            return;
        }
        if(!Boolean.FALSE.equals(remote.get("opted_out"))) return;
        if(!"NDR".equalsIgnoreCase(String.valueOf(remote.get("status")))){
            c.setState(ConversationState.ESCALATED);
            c.setOutcome(ConversationOutcome.ESCALATED);
            c.setReminderAt(null);
            audit(c,s,"REMOTE_STATUS_CHANGED");
            return;
        }
        String text=CustomerInterpretation.say(c.getLanguage(),
                "Just checking in about your delivery. Please reply when convenient so we can help. Reply STOP to stop messages.",
                "Aapki delivery ke baare mein ek reminder. Jab convenient ho reply karein. Messages band karne ke liye STOP likhein.",
                "आपकी डिलीवरी के बारे में एक याद दिला रहे हैं। सुविधा होने पर जवाब दें। संदेश बंद करने के लिए STOP लिखें।",
                "உங்கள் டெலிவரி குறித்த ஒரு நினைவூட்டல். வசதியான போது பதிலளிக்கவும். செய்திகளை நிறுத்த STOP என எழுதவும்.");
        Message m=new Message();
        m.setConversation(c);
        m.setSender(MessageSender.AGENT);
        m.setMaskedText(text);
        m.setDetectedLanguage(c.getLanguage());
        messages.save(m);
        c.setReminderCount(c.getReminderCount()+1);
        c.setLastMessageAt(now);
        c.setReminderAt(now.plusMinutes(escalationDelay));
        audit(c,s,"REMINDER_SENT");
    }

    private static ConversationOutcome noReplyOutcome(){
        try{return ConversationOutcome.valueOf("NO_REPLY");}
        catch(IllegalArgumentException ex){return ConversationOutcome.ESCALATED;}
    }

    private void audit(Conversation c,Shipment s,String action){
        jdbc.update("""
                INSERT INTO audit_logs(tenant_id,conversation_id,actor,action,entity_type,entity_id,created_at)
                VALUES (?,?,'SYSTEM',?,'CONVERSATION',?,UTC_TIMESTAMP(6))
                """,s.getTenant().getId(),c.getId(),action,c.getId());
    }
}