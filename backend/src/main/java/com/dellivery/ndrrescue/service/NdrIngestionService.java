package com.dellivery.ndrrescue.service;

import com.dellivery.ndrrescue.entity.*;
import com.dellivery.ndrrescue.enums.*;
import com.dellivery.ndrrescue.repository.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;

@Service
public class NdrIngestionService {

    private final ShipmentRepository shipmentRepository;
    private final NdrEventRepository ndrEventRepository;
    private final TenantRepository tenantRepository;

    public NdrIngestionService(
            ShipmentRepository shipmentRepository,
            NdrEventRepository ndrEventRepository,
            TenantRepository tenantRepository
    ) {
        this.shipmentRepository = shipmentRepository;
        this.ndrEventRepository = ndrEventRepository;
        this.tenantRepository = tenantRepository;
    }

    @Transactional
    public NdrEvent ingest(
            Long tenantId,
            Map<String, Object> event,
            EventSource source
    ) {

        String awb = requiredString(event, "awb");

        String externalEventId =
                requiredString(event, "ndr_id");

        String reasonCode =
                requiredString(event, "reason_code");

        Tenant tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Tenant not found"
                        )
                );

        if (!tenant.isActive()) {
            throw new IllegalStateException(
                    "Tenant is inactive"
            );
        }

        Shipment shipment = shipmentRepository
                .findByTenantIdAndAwb(tenantId, awb)
                .orElseGet(() -> {

                    Shipment created = new Shipment();

                    created.setTenant(tenant);
                    created.setAwb(awb);
                    created.setStatus("NDR");

                    return created;
                });

        // Ignore events that have already been ingested.
        if (shipment.getId() != null) {

            var existing = ndrEventRepository
                    .findByShipmentIdAndExternalEventId(
                            shipment.getId(),
                            externalEventId
                    );

            if (existing.isPresent()) {
                return existing.get();
            }
        }

        shipment.setBrand(
                stringValue(event.get("brand"))
        );

        shipment.setPaymentMode(
                stringValue(event.get("payment_mode"))
        );

        Object codAmount = event.get("cod_amount");

        if (codAmount != null) {

            shipment.setCodAmount(
                    new BigDecimal(codAmount.toString())
            );
        }

        // Extract only necessary customer information.
        if (event.get("customer") instanceof Map<?, ?> customer) {

            Object language =
                    customer.get("preferred_language");

            if (language != null) {
                shipment.setPreferredLanguage(
                        language.toString()
                );
            }
        }

        if (event.get("address") instanceof Map<?, ?> address) {

            Object pincode = address.get("pincode");

            if (pincode != null) {
                shipment.setPincode(pincode.toString());
            }
        }

        shipment = shipmentRepository.save(shipment);

        NdrEvent ndrEvent = new NdrEvent();

        ndrEvent.setShipment(shipment);
        ndrEvent.setExternalEventId(externalEventId);
        ndrEvent.setReasonCode(reasonCode);
        ndrEvent.setSource(source);

        ndrEvent.setStatus(
                shipment.isOptedOut()
                        ? NdrStatus.CLOSED
                        : NdrStatus.OPEN
        );

        Object attemptNumber = event.get("attempt_no");

        if (attemptNumber instanceof Number number) {

            ndrEvent.setAttemptNumber(
                    number.intValue()
            );
        }

        ndrEvent.setOccurredAt(
                parseTimestamp(event.get("attempted_at"))
        );

        return ndrEventRepository.save(ndrEvent);
    }

    private String requiredString(
            Map<String, Object> data,
            String field
    ) {

        String value = stringValue(data.get(field));

        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(
                    "Missing required TMS field: " + field
            );
        }

        return value;
    }

    private String stringValue(Object value) {

        return value == null
                ? null
                : value.toString();
    }

    private LocalDateTime parseTimestamp(Object value) {

        if (value == null) {
            return null;
        }

        String timestamp = value.toString();

        try {

            return OffsetDateTime.parse(timestamp)
                    .withOffsetSameInstant(ZoneOffset.UTC)
                    .toLocalDateTime();

        } catch (java.time.format.DateTimeParseException e) {

            // Do not assume a timezone for an ambiguous timestamp.
            return null;
        }
    }
}