package com.erp.backend.repositories;

import com.erp.backend.entities.Invoice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface InvoiceRepository extends JpaRepository<Invoice, Long> {
    @Query("SELECT i FROM Invoice i WHERE i.tenant.id = :tenantId ORDER BY i.issueDate DESC, i.id DESC")
    List<Invoice> findByTenantId(@Param("tenantId") Long tenantId);

    @Query("SELECT i FROM Invoice i WHERE i.id = :id AND i.tenant.id = :tenantId")
    Optional<Invoice> findByIdAndTenantId(@Param("id") Long id, @Param("tenantId") Long tenantId);

    @Query("SELECT COUNT(i) FROM Invoice i WHERE i.tenant.id = :tenantId")
    long countByTenantId(@Param("tenantId") Long tenantId);
}
