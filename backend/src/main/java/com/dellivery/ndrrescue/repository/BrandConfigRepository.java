package com.dellivery.ndrrescue.repository;
import com.dellivery.ndrrescue.entity.BrandConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
public interface BrandConfigRepository
        extends JpaRepository<BrandConfig, Long> {
    Optional<BrandConfig> findByTenantIdAndBrandNameAndActiveTrue(
            Long tenantId, String brandName);
    List<BrandConfig> findByTenantId(Long tenantId);
}
