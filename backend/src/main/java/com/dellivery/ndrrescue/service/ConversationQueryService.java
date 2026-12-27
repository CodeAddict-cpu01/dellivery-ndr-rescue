package com.dellivery.ndrrescue.service;

import com.dellivery.ndrrescue.entity.Conversation;
import com.dellivery.ndrrescue.repository.ConversationRepository;
import com.dellivery.ndrrescue.repository.MessageRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ConversationQueryService {

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;

    public ConversationQueryService(
            ConversationRepository conversationRepository,
            MessageRepository messageRepository
    ) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getConversation(
            Long tenantId,
            String conversationId
    ) {

        Conversation conversation = conversationRepository
                .findByIdAndNdrEventShipmentTenantId(
                        conversationId,
                        tenantId
                )
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Conversation not found"
                        )
                );

        List<Map<String, Object>> messages =
                messageRepository
                        .findByConversationIdOrderByCreatedAtAscIdAsc(
                                conversationId
                        )
                        .stream()
                        .map(message -> {

                            Map<String, Object> result =
                                    new LinkedHashMap<>();

                            result.put("id", message.getId());

                            result.put(
                                    "sender",
                                    message.getSender().name()
                            );

                            result.put(
                                    "text",
                                    message.getMaskedText()
                            );

                            result.put(
                                    "language",
                                    message.getDetectedLanguage()
                            );

                            result.put(
                                    "created_at",
                                    message.getCreatedAt()
                            );

                            return result;

                        })
                        .toList();

        Map<String, Object> response =
                new LinkedHashMap<>();

        response.put(
                "conversation_id",
                conversation.getId()
        );

        response.put(
                "awb",
                conversation.getNdrEvent()
                        .getShipment().getAwb()
        );

        response.put(
                "reason_code",
                conversation.getNdrEvent().getReasonCode()
        );

        response.put(
                "language",
                conversation.getLanguage()
        );

        response.put(
                "state",
                conversation.getState().name()
        );

        response.put(
                "outcome",
                conversation.getOutcome()
        );

        response.put(
                "human_takeover",
                conversation.isHumanTakeover()
        );

        response.put(
                "reminder_count",
                conversation.getReminderCount()
        );

        response.put("messages", messages);

        return response;
    }
}