package com.dellivery.ndrrescue.repository;
import com.dellivery.ndrrescue.entity.Shipment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
public interface ShipmentRepository
        extends JpaRepository<Shipment, Long> {
    Optional<Shipment> findByTenantIdAndAwb(
            Long tenantId, String awb);
    List<Shipment> findByTenantId(Long tenantId);
    List<Shipment> findByTenantIdAndStatus(
            Long tenantId, String status);
    List<Shipment> findByTenantIdAndBrand(
            Long tenantId, String brand);
    long countByTenantId(Long tenantId);
}
