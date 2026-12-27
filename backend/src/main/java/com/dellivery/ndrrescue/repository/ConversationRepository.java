package com.dellivery.ndrrescue.repository;
import com.dellivery.ndrrescue.entity.Conversation;
import com.dellivery.ndrrescue.enums.ConversationState;
import com.dellivery.ndrrescue.enums.ConversationOutcome;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
public interface ConversationRepository
        extends JpaRepository<Conversation, String> {
    Optional<Conversation> findByNdrEventId(Long ndrEventId);
    Optional<Conversation> findByIdAndNdrEventShipmentTenantId(
            String id, Long tenantId);
    List<Conversation>
        findByNdrEventShipmentTenantIdOrderByCreatedAtDesc(
            Long tenantId);
    List<Conversation> findByNdrEventShipmentTenantIdAndState(
            Long tenantId, ConversationState state);
    List<Conversation>
        findByStateAndReminderAtLessThanEqualAndHumanTakeoverFalse(
            ConversationState state, LocalDateTime time);
    long countByNdrEventShipmentTenantId(Long tenantId);
    long countByNdrEventShipmentTenantIdAndOutcome(
            Long tenantId, ConversationOutcome outcome);
}
