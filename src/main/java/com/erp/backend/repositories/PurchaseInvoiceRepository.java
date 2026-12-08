package com.erp.backend.repositories;

import com.erp.backend.entities.PurchaseInvoice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PurchaseInvoiceRepository extends JpaRepository<PurchaseInvoice, Long> {

    @Query("SELECT DISTINCT i FROM PurchaseInvoice i LEFT JOIN FETCH i.allocations WHERE i.tenant.id = :tenantId ORDER BY i.invoiceDate DESC, i.id DESC")
    List<PurchaseInvoice> findByTenant(@Param("tenantId") Long tenantId);

    @Query("SELECT i FROM PurchaseInvoice i WHERE i.id = :id AND i.tenant.id = :tenantId")
    Optional<PurchaseInvoice> findByIdAndTenantId(@Param("id") Long id, @Param("tenantId") Long tenantId);

    @Query("SELECT i FROM PurchaseInvoice i WHERE i.tenant.id = :tenantId AND i.supplierKey = :supplierKey AND i.invoiceNumber = :invoiceNumber")
    Optional<PurchaseInvoice> findDuplicate(@Param("tenantId") Long tenantId, @Param("supplierKey") String supplierKey,
                                            @Param("invoiceNumber") String invoiceNumber);
}
