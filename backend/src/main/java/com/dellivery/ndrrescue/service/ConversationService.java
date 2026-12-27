package com.dellivery.ndrrescue.service;

import com.dellivery.ndrrescue.agent.OpeningMessageService;
import com.dellivery.ndrrescue.client.TmsClient;
import com.dellivery.ndrrescue.entity.*;
import com.dellivery.ndrrescue.enums.*;
import com.dellivery.ndrrescue.repository.*;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;

@Service
public class ConversationService {

    private final ConversationRepository conversationRepository;
    private final NdrEventRepository ndrEventRepository;
    private final MessageRepository messageRepository;
    private final OpeningMessageService openingMessageService;
    private final TenantService tenantService;
    private final TmsClient tmsClient;
    private final EntityManager entityManager;
    @org.springframework.beans.factory.annotation.Value("${reminders.delay-minutes:30}")
    private int reminderDelayMinutes = 30;

    public ConversationService(
            ConversationRepository conversationRepository,
            NdrEventRepository ndrEventRepository,
            MessageRepository messageRepository,
            OpeningMessageService openingMessageService,
            TenantService tenantService,
            TmsClient tmsClient,
            EntityManager entityManager
    ) {
        this.conversationRepository = conversationRepository;
        this.ndrEventRepository = ndrEventRepository;
        this.messageRepository = messageRepository;
        this.openingMessageService = openingMessageService;
        this.tenantService = tenantService;
        this.tmsClient = tmsClient;
        this.entityManager = entityManager;
    }

    @Transactional
    public String startConversation(
            Long tenantId,
            Long ndrEventId
    ) {

        NdrEvent event = entityManager.find(
                NdrEvent.class,
                ndrEventId,
                LockModeType.PESSIMISTIC_WRITE
        );

        if (event == null) {
            throw new IllegalArgumentException(
                    "NDR event not found"
            );
        }

        Shipment shipment = event.getShipment();

        Tenant tenant = shipment.getTenant();

        if (!tenant.getId().equals(tenantId)) {
            throw new IllegalArgumentException(
                    "NDR event not found"
            );
        }

        if (!tenant.isActive()) {
            throw new IllegalStateException(
                    "Tenant is inactive"
            );
        }

        entityManager.lock(
                shipment,
                LockModeType.PESSIMISTIC_WRITE
        );

        var existing = conversationRepository
                .findByNdrEventId(ndrEventId);

        if (existing.isPresent()) {
            return existing.get().getId();
        }

        if (event.getStatus() != NdrStatus.OPEN
                || shipment.isOptedOut()) {

            throw new IllegalStateException(
                    "NDR is not eligible for outreach"
            );
        }

        String apiKey = tenantService.getApiKey(tenant);

        Map<String, Object> remoteShipment =
                tmsClient.getShipment(
                        apiKey,
                        shipment.getAwb()
                );

        if (!Boolean.FALSE.equals(
                remoteShipment.get("opted_out"))) {

            throw new IllegalStateException(
                    "Customer outreach permission unavailable"
            );
        }

        if (!"NDR".equalsIgnoreCase(
                String.valueOf(remoteShipment.get("status")))) {

            throw new IllegalStateException(
                    "Shipment is no longer in NDR status"
            );
        }

        String language =
                openingMessageService.normalizeLanguage(
                        shipment.getPreferredLanguage()
                );

        LocalDateTime now =
                LocalDateTime.now(ZoneOffset.UTC);

        Conversation conversation = new Conversation();

        conversation.setNdrEvent(event);
        conversation.setLanguage(language);

        conversation.setState(
                ConversationState.AWAITING_RESPONSE
        );

        conversation.setLastMessageAt(now);
        conversation.setReminderAt(now.plusMinutes(Math.max(1, reminderDelayMinutes)));

        conversation = conversationRepository.save(
                conversation
        );

        Message message = new Message();

        message.setConversation(conversation);
        message.setSender(MessageSender.AGENT);

        message.setMaskedText(
                openingMessageService.generate(
                        event.getReasonCode(),
                        language
                )
        );

        message.setDetectedLanguage(language);

        messageRepository.save(message);

        event.setStatus(NdrStatus.PROCESSING);
        event.setProcessedAt(now);

        ndrEventRepository.save(event);

        return conversation.getId();
    }
}