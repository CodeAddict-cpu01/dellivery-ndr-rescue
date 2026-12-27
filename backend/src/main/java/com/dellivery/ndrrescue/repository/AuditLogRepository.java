package com.dellivery.ndrrescue.repository;
import com.dellivery.ndrrescue.entity.AuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface AuditLogRepository
        extends JpaRepository<AuditLog, Long> {
    List<AuditLog> findByTenantIdOrderByCreatedAtDesc(
            Long tenantId);
    List<AuditLog> findByConversationIdOrderByCreatedAtAsc(
            String conversationId);
}
