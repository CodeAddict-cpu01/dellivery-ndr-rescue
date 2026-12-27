package com.dellivery.ndrrescue.service;

import com.dellivery.ndrrescue.client.TmsClient;
import com.dellivery.ndrrescue.entity.*;
import com.dellivery.ndrrescue.enums.*;
import com.dellivery.ndrrescue.repository.MessageRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.time.*;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ReminderServiceUnitTest {
    private final EntityManager em=mock(EntityManager.class);
    private final MessageRepository messages=mock(MessageRepository.class);
    private final TenantService tenants=mock(TenantService.class);
    private final TmsClient tms=mock(TmsClient.class);
    private final ConversationMemoryService memory=mock(ConversationMemoryService.class);
    private final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    private final Conversation c=new Conversation();
    private final NdrEvent event=new NdrEvent();
    private final Shipment s=new Shipment();
    private final Tenant t=new Tenant();
    private final ReminderService service=new ReminderService(em,messages,tenants,tms,memory,jdbc,30);

    @BeforeEach void setup(){
        t.setId(1L);t.setActive(true);s.setTenant(t);s.setAwb("TEST-AWB");s.setOptedOut(false);
        event.setShipment(s);c.setNdrEvent(event);c.setLanguage("en");c.setState(ConversationState.AWAITING_RESPONSE);
        due();
        when(em.find(Conversation.class,c.getId(),LockModeType.PESSIMISTIC_WRITE)).thenReturn(c);
        when(tenants.getApiKey(t)).thenReturn("test-key");
        when(tms.getShipment("test-key","TEST-AWB")).thenReturn(Map.of("status","NDR","opted_out",false));
    }
    private void due(){c.setReminderAt(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1));}
    @Test void sendsOneReminderAndEscalatesWithoutSecondMessage(){
        service.process(c.getId());
        assertEquals(1,c.getReminderCount());
        assertNotNull(c.getReminderAt());
        verify(messages,times(1)).save(any(Message.class));
        service.process(c.getId()); // not due
        due();
        service.process(c.getId()); // now escalate
        assertEquals(ConversationState.ESCALATED,c.getState());
        assertNull(c.getReminderAt());
        verify(messages,times(1)).save(any(Message.class));
        verify(tms,times(1)).getShipment("test-key","TEST-AWB");
    }
    @Test void localOptOutSuppressesReminder(){
        s.setOptedOut(true);
        service.process(c.getId());
        assertEquals(0,c.getReminderCount());
        assertNull(c.getReminderAt());
        verifyNoInteractions(messages,tms);
    }
    @Test void remoteOptOutSuppressesReminder(){
        when(tms.getShipment("test-key","TEST-AWB")).thenReturn(Map.of("status","NDR","opted_out",true));
        service.process(c.getId());
        assertTrue(s.isOptedOut());
        assertEquals(ConversationState.OPTED_OUT,c.getState());
        assertEquals(0,c.getReminderCount());
        verifyNoInteractions(messages);
    }
    @Test void humanTakeoverSuppressesReminder(){
        c.setHumanTakeover(true);
        service.process(c.getId());
        assertEquals(0,c.getReminderCount());
        verifyNoInteractions(messages,tms);
    }
}