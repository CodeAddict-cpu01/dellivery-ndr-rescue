package com.dellivery.ndrrescue.scheduler;

import com.dellivery.ndrrescue.service.ReminderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name="reminders.enabled",havingValue="true",matchIfMissing=true)
public class ReminderScheduler {
    private static final Logger log=LoggerFactory.getLogger(ReminderScheduler.class);
    private final JdbcTemplate jdbc;
    private final ReminderService reminders;
    public ReminderScheduler(JdbcTemplate jdbc,ReminderService reminders){this.jdbc=jdbc;this.reminders=reminders;}

    @Scheduled(fixedDelayString="${reminders.interval-ms:15000}",initialDelayString="${reminders.initial-delay-ms:15000}")
    public void run(){
        try{
            var ids=jdbc.queryForList("""
                    SELECT c.id FROM conversations c JOIN ndr_events n ON n.id=c.ndr_event_id
                    JOIN shipments s ON s.id=n.shipment_id JOIN tenants t ON t.id=s.tenant_id
                    WHERE c.state IN ('AWAITING_RESPONSE','COLLECTING_DETAILS','AWAITING_CONFIRMATION')
                      AND c.reminder_at IS NOT NULL AND c.reminder_at<=UTC_TIMESTAMP(6)
                      AND c.human_takeover=FALSE AND s.opted_out=FALSE AND t.active=TRUE
                      AND t.name NOT LIKE 'Eval tenant %'
                    ORDER BY c.reminder_at LIMIT 12
                    """,String.class);
            for(String id:ids){
                try{reminders.process(id);}
                catch(RuntimeException ex){log.warn("Reminder processing failed: {}",ex.getClass().getSimpleName());}
            }
        }catch(RuntimeException ex){log.warn("Reminder scan failed: {}",ex.getClass().getSimpleName());}
    }
}