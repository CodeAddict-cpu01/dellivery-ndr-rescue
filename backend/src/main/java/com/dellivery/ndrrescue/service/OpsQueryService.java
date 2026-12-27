package com.dellivery.ndrrescue.service;

import com.dellivery.ndrrescue.client.TmsClient;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

@Service
public class OpsQueryService {
    private final JdbcTemplate jdbc;
    private final ConversationQueryService conversations;
    private final TenantService tenants;
    private final TmsClient tms;

    private static final String JOIN = """
            FROM ndr_events n
            JOIN shipments s ON s.id = n.shipment_id
            LEFT JOIN conversations c ON c.ndr_event_id = n.id
            """;
    private static final String FIELDS = """
            SELECT n.id AS ndr_event_id, s.id AS shipment_id, s.awb, s.brand,
                   n.reason_code, n.status AS ndr_status, n.attempt_number,
                   CAST(n.received_at AS CHAR) AS received_at,
                   CAST(n.occurred_at AS CHAR) AS occurred_at, s.status AS shipment_status,
                   s.payment_mode, s.cod_amount, s.opted_out,
                   DATE_FORMAT(s.next_attempt_date, '%Y-%m-%d') AS next_attempt_date,
                   s.next_attempt_slot, c.id AS conversation_id,
                   COALESCE(c.state, 'UNCONTACTED') AS state, c.outcome,
                   COALESCE(c.language, s.preferred_language, 'en') AS language,
                   COALESCE(c.human_takeover, FALSE) AS human_takeover,
                   COALESCE(c.reminder_count, 0) AS reminder_count,
                   CAST(c.last_message_at AS CHAR) AS last_message_at
            """;

    public OpsQueryService(JdbcTemplate jdbc, ConversationQueryService conversations,
                           TenantService tenants, TmsClient tms) {
        this.jdbc = jdbc;
        this.conversations = conversations;
        this.tenants = tenants;
        this.tms = tms;
    }

    public Map<String, Object> dashboard(Long tenantId, String search, String brand, String reason,
                                         String state, int page, int size) {
        size = Math.max(10, Math.min(100, size));
        page = Math.max(1, Math.min(10000, page));
        StringBuilder where = new StringBuilder(" WHERE s.tenant_id = ? ");
        List<Object> args = new ArrayList<>();
        args.add(tenantId);
        if (has(search)) {
            String q = search.strip();
            if (q.length() > 150) q = q.substring(0,150);
            where.append(" AND (s.awb LIKE CONCAT('%', ?, '%') OR s.brand LIKE CONCAT('%', ?, '%')) ");
            args.add(q);
            args.add(q);
        }
        if (has(brand)) { where.append(" AND s.brand = ? "); args.add(brand); }
        if (has(reason)) { where.append(" AND n.reason_code = ? "); args.add(reason); }
        if ("HUMAN_QUEUE".equals(state)) { where.append(" AND c.state IN ('ESCALATED','HUMAN_TAKEOVER') "); }
        else if (has(state)) { where.append(" AND COALESCE(c.state, 'UNCONTACTED') = ? "); args.add(state); }

        Long total = jdbc.queryForObject("SELECT COUNT(*) " + JOIN + where, Long.class, args.toArray());
        long count = total == null ? 0 : total;
        int pages = Math.max(1, (int) Math.ceil(count / (double) size));
        page = Math.min(page, pages);
        List<Object> listArgs = new ArrayList<>(args);
        listArgs.add(size);
        listArgs.add((page - 1) * size);
        List<Map<String,Object>> rows = jdbc.queryForList(FIELDS + JOIN + where + """
                ORDER BY CASE
                    WHEN c.state IN ('ESCALATED','HUMAN_TAKEOVER') THEN 0
                    WHEN c.state = 'WRITEBACK_PENDING' THEN 1
                    WHEN c.state IN ('AWAITING_CONFIRMATION','COLLECTING_DETAILS','AWAITING_RESPONSE') THEN 2
                    WHEN c.id IS NULL THEN 3
                    ELSE 4 END,
                    n.received_at DESC, n.id DESC
                LIMIT ? OFFSET ?
                """, listArgs.toArray());

        List<String> brands = jdbc.queryForList("""
                SELECT DISTINCT brand FROM shipments
                WHERE tenant_id = ? AND brand IS NOT NULL ORDER BY brand
                """, String.class, tenantId);
        List<String> reasons = jdbc.queryForList("""
                SELECT DISTINCT n.reason_code FROM ndr_events n
                JOIN shipments s ON s.id=n.shipment_id WHERE s.tenant_id=? ORDER BY n.reason_code
                """, String.class, tenantId);

        Map<String,Object> result = new LinkedHashMap<>();
        result.put("items",rows);
        result.put("total",count);
        result.put("page",page);
        result.put("page_size",size);
        result.put("pages",pages);
        result.put("brands",brands);
        result.put("reasons",reasons);
        result.put("metrics",metrics(tenantId));
        return result;
    }

    // Aggregate-only; do not fetch shipment rows or conversation transcripts.
    public Map<String,Object> reviewerMetrics(Long tenantId) {
        return metrics(tenantId);
    }

    private Map<String,Object> metrics(Long tenantId) {
        Map<String,Object> m = jdbc.queryForMap("""
                SELECT COUNT(*) AS total_ndrs,
                       COUNT(c.id) AS contacted,
                       COALESCE(SUM(CASE WHEN c.state IN ('RESOLVED','OPTED_OUT','CLOSED')
                                   THEN 1 ELSE 0 END),0) AS resolved,
                       COALESCE(SUM(CASE WHEN c.state='RESOLVED' AND c.outcome IN
                         ('REATTEMPT_SCHEDULED','ADDRESS_UPDATED','PREPAID_PENDING')
                                   THEN 1 ELSE 0 END),0) AS rescue_actions,
                       COALESCE(SUM(CASE WHEN c.state IN ('HUMAN_TAKEOVER','ESCALATED')
                                   THEN 1 ELSE 0 END),0) AS human_queue,
                       COALESCE(SUM(CASE WHEN c.state='WRITEBACK_PENDING'
                                   THEN 1 ELSE 0 END),0) AS pending_writebacks,
                       COALESCE(SUM(c.estimated_cost_inr),0) AS model_cost_inr
                """ + JOIN + " WHERE s.tenant_id=?",tenantId);
        long contacted = number(m.get("contacted"));
        long rescued = number(m.get("rescue_actions"));
        Map<String,Object> result = new LinkedHashMap<>(m);
        result.put("rescue_percentage",contacted == 0 ? 0.0 : Math.round(1000.0 * rescued / contacted) / 10.0);

        List<Long> durations = jdbc.queryForList("""
                SELECT TIMESTAMPDIFF(SECOND, c.created_at, c.resolved_at)
                """ + JOIN + """
                 WHERE s.tenant_id=? AND c.resolved_at IS NOT NULL
                   AND c.state IN ('RESOLVED','OPTED_OUT','CLOSED')
                ORDER BY 1
                """, Long.class, tenantId).stream().filter(v -> v != null && v >= 0).toList();
        Double median = null;
        if (!durations.isEmpty()) {
            int mid = durations.size()/2;
            double seconds = durations.size()%2==0
                    ? (durations.get(mid-1) + durations.get(mid))/2.0 : durations.get(mid);
            median = Math.round(seconds/6.0)/10.0;
        }
        result.put("median_resolution_minutes",median);
        return result;
    }

    public Map<String,Object> detail(Long tenantId, Long ndrId) {
        Map<String,Object> row = ndr(tenantId, ndrId);
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("shipment", row);
        Object id = row.get("conversation_id");
        result.put("conversation", id == null ? null : conversations.getConversation(tenantId, id.toString()));
        result.put("timeline", localTimeline(number(row.get("shipment_id"))));
        return result;
    }

    public List<Map<String,Object>> remoteTimeline(Long tenantId, Long ndrId) {
        Map<String,Object> row = ndr(tenantId, ndrId);
        String key = tenants.getApiKey(tenants.getTenant(tenantId));
        Map<String,Object> shipment = tms.getShipment(key, String.valueOf(row.get("awb")));
        if (!(shipment.get("timeline") instanceof List<?> events)) return List.of();
        List<Map<String,Object>> result = new ArrayList<>();
        for (Object item : events) {
            if (!(item instanceof Map<?,?> event)) continue;
            String name = String.valueOf(event.get("event"));
            if (!name.matches("[A-Z0-9_]{1,80}")) name="TMS_EVENT";
            Map<String,Object> entry = new LinkedHashMap<>();
            entry.put("at_time",event.get("at"));
            entry.put("event_type",name);
            entry.put("detail","Verified TMS timeline event");
            entry.put("source","TMS");
            result.add(entry);
        }
        return result;
    }

    private Map<String,Object> ndr(Long tenantId, Long ndrId) {
        return jdbc.queryForList(FIELDS + JOIN + " WHERE s.tenant_id=? AND n.id=?",tenantId,ndrId)
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"NDR not found"));
    }

    private List<Map<String,Object>> localTimeline(long shipmentId) {
        return jdbc.queryForList("""
                SELECT CAST(COALESCE(n.occurred_at,n.received_at) AS CHAR) AS at_time,
                       'DELIVERY_FAILED' AS event_type, n.reason_code AS detail, 'LOCAL' AS source
                FROM ndr_events n WHERE n.shipment_id=?
                UNION ALL
                SELECT CAST(n.received_at AS CHAR),'NDR_INGESTED',n.source,'LOCAL'
                FROM ndr_events n WHERE n.shipment_id=?
                UNION ALL
                SELECT CAST(c.created_at AS CHAR),'CONVERSATION_STARTED',c.language,'LOCAL'
                FROM conversations c JOIN ndr_events n ON n.id=c.ndr_event_id WHERE n.shipment_id=?
                UNION ALL
                SELECT CAST(m.created_at AS CHAR),CONCAT(m.sender,'_MESSAGE'),COALESCE(m.detected_intent,'Message saved'),'LOCAL'
                FROM messages m JOIN conversations c ON c.id=m.conversation_id
                JOIN ndr_events n ON n.id=c.ndr_event_id WHERE n.shipment_id=?
                UNION ALL
                SELECT CAST(w.created_at AS CHAR),'WRITEBACK_QUEUED',w.operation_type,'LOCAL'
                FROM writeback_operations w JOIN conversations c ON c.id=w.conversation_id
                JOIN ndr_events n ON n.id=c.ndr_event_id WHERE n.shipment_id=?
                UNION ALL
                SELECT CAST(COALESCE(w.completed_at,w.updated_at) AS CHAR),CONCAT('WRITEBACK_',w.status),
                       CONCAT(w.operation_type,' · attempts ',w.attempt_count),'LOCAL'
                FROM writeback_operations w JOIN conversations c ON c.id=w.conversation_id
                JOIN ndr_events n ON n.id=c.ndr_event_id WHERE n.shipment_id=?
                UNION ALL
                SELECT CAST(a.created_at AS CHAR),a.action,a.actor,'LOCAL'
                FROM audit_logs a JOIN conversations c ON c.id=a.conversation_id
                JOIN ndr_events n ON n.id=c.ndr_event_id WHERE n.shipment_id=?
                ORDER BY at_time DESC
                LIMIT 500
                """,shipmentId,shipmentId,shipmentId,shipmentId,shipmentId,shipmentId,shipmentId);
    }

    private static boolean has(String s) { return s != null && !s.isBlank(); }
    private static long number(Object o) { return o instanceof Number n ? n.longValue() : 0L; }
}