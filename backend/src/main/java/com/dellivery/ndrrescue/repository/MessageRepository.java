package com.dellivery.ndrrescue.repository;
import com.dellivery.ndrrescue.entity.Message;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface MessageRepository
        extends JpaRepository<Message, Long> {
    List<Message> findByConversationIdOrderByCreatedAtAscIdAsc(
            String conversationId);
    long countByConversationId(String conversationId);
}
