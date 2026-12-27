package com.dellivery.ndrrescue.repository;
import com.dellivery.ndrrescue.entity.NdrEvent;
import com.dellivery.ndrrescue.enums.NdrStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
public interface NdrEventRepository
        extends JpaRepository<NdrEvent, Long> {
    Optional<NdrEvent> findByShipmentIdAndExternalEventId(
            Long shipmentId, String externalEventId);
    boolean existsByShipmentIdAndExternalEventId(
            Long shipmentId, String externalEventId);
    List<NdrEvent> findByShipmentTenantIdAndStatus(
            Long tenantId, NdrStatus status);
    List<NdrEvent> findByShipmentId(Long shipmentId);
}
