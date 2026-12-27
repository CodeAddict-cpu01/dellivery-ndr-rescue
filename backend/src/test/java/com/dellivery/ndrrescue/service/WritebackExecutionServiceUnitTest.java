package com.dellivery.ndrrescue.service;

import com.dellivery.ndrrescue.client.TmsClient;
import com.dellivery.ndrrescue.entity.*;
import com.dellivery.ndrrescue.enums.*;
import com.dellivery.ndrrescue.repository.MessageRepository;
import com.dellivery.ndrrescue.safety.EncryptionService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.*;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WritebackExecutionServiceUnitTest {
    private static final String KEY = "test-key";
    private static final String AWB = "TEST-AWB";
    private static final String LINK = "https://payments.example.test/checkout/test-token";
    private final EntityManager em = mock(EntityManager.class);
    private final TmsClient tms = mock(TmsClient.class);
    private final TenantService tenants = mock(TenantService.class);
    private final EncryptionService encryption = mock(EncryptionService.class);
    private final MessageRepository messages = mock(MessageRepository.class);
    private final ConversationMemoryService memory = mock(ConversationMemoryService.class);
    private final Conversation conversation = mock(Conversation.class);
    private final NdrEvent event = mock(NdrEvent.class);
    private final Shipment shipment = mock(Shipment.class);
    private final Tenant tenant = mock(Tenant.class);
    private final WritebackOperation operation = new WritebackOperation();
    private final WritebackExecutionService service = new WritebackExecutionService(
            em, tms, tenants, encryption, messages, memory);
    private final Map<String, Object> pendingNdr = Map.of(
            "awb", AWB, "opted_out", false, "status", "NDR", "payment_mode", "COD");

    @BeforeEach
    void setup() {
        operation.setConversation(conversation);
        operation.setStatus(OperationStatus.PENDING);
        operation.setMaxAttempts(5);
        when(conversation.getId()).thenReturn("test-conversation");
        when(conversation.getState()).thenReturn(ConversationState.WRITEBACK_PENDING);
        when(conversation.getNdrEvent()).thenReturn(event);
        when(conversation.getLanguage()).thenReturn("en");
        when(event.getShipment()).thenReturn(shipment);
        when(shipment.getTenant()).thenReturn(tenant);
        when(shipment.getAwb()).thenReturn(AWB);
        when(tenant.getId()).thenReturn(1L);
        when(tenants.getApiKey(tenant)).thenReturn(KEY);
        when(em.find(WritebackOperation.class, 11L)).thenReturn(operation);
        when(em.find(WritebackOperation.class, 11L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(operation);
        when(em.find(Conversation.class, "test-conversation", LockModeType.PESSIMISTIC_WRITE))
                .thenReturn(conversation);
        when(encryption.decrypt(anyString())).thenAnswer(i -> i.getArgument(0));
        when(encryption.encrypt(anyString())).thenReturn("encrypted-customer-content");
    }

    private void queue(OperationType type, String payload) {
        operation.setOperationType(type);
        operation.setEncryptedRequestPayload(payload);
    }

    private String date() {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        return (today.getDayOfWeek() == DayOfWeek.SUNDAY ? today.plusDays(1) : today).toString();
    }

    private void reattempt() {
        queue(OperationType.REATTEMPT, "{\"date\":\"" + date() + "\",\"slot\":\"morning\"}");
    }

    private Map<String, Object> scheduled() {
        return Map.of("awb", AWB, "opted_out", false, "status", "REATTEMPT_SCHEDULED",
                "next_attempt", Map.of("date", date(), "slot", "morning"));
    }

    private String run() { return service.execute(1L, 11L); }

    @Test
    void reattemptStillSchedulesAndDoesNotRepeatCompletedOperation() {
        reattempt();
        when(tms.getShipment(KEY, AWB)).thenReturn(pendingNdr, scheduled());
        String idempotencyKey = operation.getIdempotencyKey();
        assertEquals("SUCCEEDED", run());
        assertEquals("SUCCEEDED", run());
        verify(tms, times(1)).scheduleReattempt(KEY, AWB, date(), "morning",
                "Customer confirmed via rescue agent", idempotencyKey);
        verify(conversation).setOutcome(ConversationOutcome.REATTEMPT_SCHEDULED);
        verify(messages, times(1)).save(any(Message.class));
    }

    @Test
    void addressRequiresServiceablePinAndExactReadback() {
        queue(OperationType.ADDRESS_UPDATE,
                "line1=Flat 4, Test Road\nlandmark=Test School\ncity=Delhi\npincode=110016");
        when(tms.checkPincode(KEY, "110016")).thenReturn(Map.of("valid", true, "serviceable", true));
        when(tms.getShipment(KEY, AWB)).thenReturn(pendingNdr,
                Map.of("awb", AWB, "opted_out", false, "status", "NDR", "address",
                        Map.of("line1", "Flat 4, Test Road", "landmark", "Test School",
                                "city", "Delhi", "pincode", "110016")));
        assertEquals("SUCCEEDED", run());
        verify(tms).updateAddress(KEY, AWB, "Flat 4, Test Road", "Test School",
                "Delhi", "110016", operation.getIdempotencyKey());
        verify(shipment).setPincode("110016");
        verify(conversation).setOutcome(ConversationOutcome.ADDRESS_UPDATED);
        assertFalse(operation.getResponsePayload().toString().contains("Test Road"));
        ArgumentCaptor<Message> captor = ArgumentCaptor.forClass(Message.class);
        verify(messages).save(captor.capture());
        assertFalse(captor.getValue().getMaskedText().contains("Test Road"));
        assertEquals("encrypted-customer-content", captor.getValue().getEncryptedText());
    }

    @Test
    void unserviceablePinNeverWrites() {
        queue(OperationType.ADDRESS_UPDATE,
                "line1=Flat 4, Test Road\nlandmark=Test School\ncity=Delhi\npincode=999999");
        when(tms.getShipment(KEY, AWB)).thenReturn(pendingNdr);
        when(tms.checkPincode(KEY, "999999")).thenReturn(Map.of("valid", true, "serviceable", false));
        assertEquals("FAILED", run());
        verify(tms, never()).updateAddress(anyString(), anyString(), anyString(),
                anyString(), anyString(), anyString(), anyString());
        verify(conversation).setOutcome(ConversationOutcome.ESCALATED);
    }

    @Test
    void prepaidLinkIsEncryptedAndPaymentRemainsPending() {
        queue(OperationType.PREPAID_CONVERSION, "");
        Map<String, Object> prepaid = Map.of("awb", AWB, "opted_out", false,
                "status", "NDR", "payment_mode", "PREPAID_PENDING", "payment_link", LINK);
        when(tms.getShipment(KEY, AWB)).thenReturn(pendingNdr, prepaid);
        when(tms.convertToPrepaid(KEY, AWB, operation.getIdempotencyKey())).thenReturn(prepaid);
        assertEquals("SUCCEEDED", run());
        verify(shipment).setPaymentMode("PREPAID_PENDING");
        verify(conversation).setOutcome(ConversationOutcome.PREPAID_PENDING);
        verify(encryption).encrypt(contains(LINK));
        ArgumentCaptor<Message> captor = ArgumentCaptor.forClass(Message.class);
        verify(messages).save(captor.capture());
        assertFalse(captor.getValue().getMaskedText().contains(LINK));
        assertEquals("encrypted-customer-content", captor.getValue().getEncryptedText());
        assertFalse(operation.getResponsePayload().toString().contains(LINK));
    }

    @Test
    void rtoConfirmedOnlyAfterReadback() {
        queue(OperationType.RTO_CONFIRMATION, "reason=Customer confirmed return");
        when(tms.getShipment(KEY, AWB)).thenReturn(pendingNdr,
                Map.of("awb", AWB, "opted_out", false, "status", "RTO_CONFIRMED"));
        assertEquals("SUCCEEDED", run());
        verify(tms).confirmRto(KEY, AWB, "Customer confirmed return", operation.getIdempotencyKey());
        verify(conversation).setOutcome(ConversationOutcome.RTO_CONFIRMED);
    }

    @Test
    void stopWritesEvenAfterLocalOptOutAndSendsNoSecondReply() {
        queue(OperationType.OPT_OUT, "");
        when(shipment.isOptedOut()).thenReturn(true);
        when(conversation.getState()).thenReturn(ConversationState.OPTED_OUT);
        when(tms.getShipment(KEY, AWB)).thenReturn(pendingNdr,
                Map.of("awb", AWB, "status", "NDR", "opted_out", true));
        assertEquals("SUCCEEDED", run());
        verify(tms).optOut(KEY, AWB, operation.getIdempotencyKey());
        verify(conversation).setOutcome(ConversationOutcome.OPTED_OUT);
        verify(messages, never()).save(any());
    }

    @Test
    void remoteOptOutCancelsNonStopAction() {
        reattempt();
        when(tms.getShipment(KEY, AWB)).thenReturn(
                Map.of("awb", AWB, "status", "NDR", "opted_out", true));
        assertEquals("CANCELLED", run());
        verify(shipment).setOptedOut(true);
        verify(tms, never()).scheduleReattempt(anyString(), anyString(), anyString(),
                anyString(), anyString(), anyString());
        verify(messages, never()).save(any());
    }

    @Test
    void lostVerificationResponseReconcilesWithoutAnotherWrite() {
        reattempt();
        when(tms.getShipment(KEY, AWB)).thenReturn(pendingNdr)
                .thenThrow(new IllegalStateException("simulated lost response"))
                .thenReturn(scheduled());
        String idempotencyKey = operation.getIdempotencyKey();
        assertEquals("RETRY_PENDING", run());
        operation.setNextRetryAt(null);
        assertEquals("SUCCEEDED", run());
        assertEquals(idempotencyKey, operation.getIdempotencyKey());
        verify(tms, times(1)).scheduleReattempt(KEY, AWB, date(), "morning",
                "Customer confirmed via rescue agent", idempotencyKey);
        verify(messages, times(1)).save(any(Message.class));
    }

    @Test
    void lostWriteResponseReconcilesCommittedReschedule() {
        reattempt();
        when(tms.getShipment(KEY, AWB)).thenReturn(pendingNdr, scheduled());
        String idempotencyKey = operation.getIdempotencyKey();
        when(tms.scheduleReattempt(KEY, AWB, date(), "morning",
                "Customer confirmed via rescue agent", idempotencyKey))
                .thenThrow(new IllegalStateException("simulated lost write response"));
        assertEquals("RETRY_PENDING", run());
        operation.setNextRetryAt(null);
        assertEquals("SUCCEEDED", run());
        verify(tms, times(1)).scheduleReattempt(KEY, AWB, date(), "morning",
                "Customer confirmed via rescue agent", idempotencyKey);
    }

    @Test
    void mismatchedReadbackDoesNotConfirmSuccess() {
        queue(OperationType.RTO_CONFIRMATION, "reason=Customer confirmed return");
        when(tms.getShipment(KEY, AWB)).thenReturn(pendingNdr, pendingNdr);
        assertEquals("RETRY_PENDING", run());
        verify(conversation, never()).setOutcome(ConversationOutcome.RTO_CONFIRMED);
        verify(messages, never()).save(any());
    }

    @Test
    void failedStopKeepsLocalSuppression() {
        queue(OperationType.OPT_OUT, "");
        when(shipment.isOptedOut()).thenReturn(true);
        when(conversation.getState()).thenReturn(ConversationState.OPTED_OUT);
        operation.setMaxAttempts(1);
        when(tms.getShipment(KEY, AWB)).thenThrow(new IllegalStateException("simulated outage"));
        assertEquals("FAILED", run());
        verify(conversation, never()).setState(ConversationState.ESCALATED);
        verify(shipment, never()).setOptedOut(false);
        verify(messages, never()).save(any());
    }
}