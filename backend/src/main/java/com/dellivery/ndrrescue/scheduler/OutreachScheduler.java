package com.dellivery.ndrrescue.scheduler;

import com.dellivery.ndrrescue.service.ConversationService;
import com.dellivery.ndrrescue.service.TenantService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Optional bounded outreach for the ordinary polling tenant, never evaluator tenants. */
@Component
@ConditionalOnProperty(name="outreach.enabled",havingValue="true")
public class OutreachScheduler {
    private static final Logger log=LoggerFactory.getLogger(OutreachScheduler.class);
    private final JdbcTemplate jdbc;
    private final TenantService tenants;
    private final ConversationService conversations;
    public OutreachScheduler(JdbcTemplate jdbc,TenantService tenants,ConversationService conversations){
        this.jdbc=jdbc;this.tenants=tenants;this.conversations=conversations;
    }

    @Scheduled(fixedDelayString="${outreach.interval-ms:60000}",initialDelayString="${outreach.initial-delay-ms:15000}")
    public void run(){
        try{
            Long tenantId=tenants.registerDefaultTenant().getId();
            var events=jdbc.queryForList("""
                    SELECT n.id FROM ndr_events n JOIN shipments s ON s.id=n.shipment_id
                    LEFT JOIN conversations c ON c.ndr_event_id=n.id
                    WHERE s.tenant_id=? AND n.status='OPEN' AND s.opted_out=FALSE AND c.id IS NULL
                    ORDER BY n.received_at DESC,n.id DESC LIMIT 3
                    """,Long.class,tenantId);
            for(Long eventId:events){
                try{conversations.startConversation(tenantId,eventId);}
                catch(RuntimeException ex){log.warn("Outreach not started: {}",ex.getClass().getSimpleName());}
            }
        }catch(RuntimeException ex){log.warn("Outreach scan failed: {}",ex.getClass().getSimpleName());}
    }
}