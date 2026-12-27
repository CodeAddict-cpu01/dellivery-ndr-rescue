package com.dellivery.ndrrescue.repository;
import com.dellivery.ndrrescue.entity.WritebackOperation;
import com.dellivery.ndrrescue.enums.OperationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
public interface WritebackOperationRepository
        extends JpaRepository<WritebackOperation, Long> {
    Optional<WritebackOperation> findByIdempotencyKey(
            String idempotencyKey);
    List<WritebackOperation>
        findByConversationIdOrderByCreatedAtAsc(
            String conversationId);
    List<WritebackOperation> findByStatus(
            OperationStatus status);
    List<WritebackOperation>
        findByStatusAndNextRetryAtLessThanEqual(
            OperationStatus status, LocalDateTime time);
    List<WritebackOperation>
        findByStatusAndLeaseUntilLessThanEqual(
            OperationStatus status, LocalDateTime time);
}
