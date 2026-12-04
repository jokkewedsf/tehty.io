package com.erp.backend.repositories;

import com.erp.backend.entities.Material;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface MaterialRepository extends JpaRepository<Material, Long> {
    @Query("SELECT m FROM Material m WHERE m.id = :id AND m.tenant.id = :tenantId")
    Optional<Material> findByIdAndTenantId(@Param("id") Long id, @Param("tenantId") Long tenantId);

    @Query("SELECT m FROM Material m WHERE m.tenant.id = :tenantId ORDER BY m.name")
    List<Material> findByTenantId(@Param("tenantId") Long tenantId);

    @Query("SELECT m FROM Material m WHERE m.tenant.id = :tenantId AND m.sku = :sku")
    Optional<Material> findBySkuAndTenant(@Param("sku") String sku, @Param("tenantId") Long tenantId);

    @Query("SELECT m FROM Material m WHERE m.tenant.id = :tenantId AND m.stockQuantity < m.reorderPoint")
    List<Material> findLowStockItems(@Param("tenantId") Long tenantId);
}
