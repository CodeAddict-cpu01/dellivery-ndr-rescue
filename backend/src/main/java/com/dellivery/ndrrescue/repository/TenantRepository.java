package com.dellivery.ndrrescue.repository;
import com.dellivery.ndrrescue.entity.Tenant;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
public interface TenantRepository
        extends JpaRepository<Tenant, Long> {
    Optional<Tenant> findByExternalTenantId(String externalTenantId);
    List<Tenant> findByActiveTrue();
}
