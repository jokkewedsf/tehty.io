package com.erp.backend.repositories;

import com.erp.backend.entities.Product;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, Long> {
    Optional<Product> findByTenantIdAndCode(Long tenantId, String code);

    @Query("SELECT p FROM Product p WHERE p.id = :id AND p.tenant.id = :tenantId")
    Optional<Product> findByIdAndTenantId(@Param("id") Long id, @Param("tenantId") Long tenantId);

    @Query("SELECT p FROM Product p WHERE p.tenant.id = :tenantId")
    List<Product> findByTenantId(@Param("tenantId") Long tenantId);
}
