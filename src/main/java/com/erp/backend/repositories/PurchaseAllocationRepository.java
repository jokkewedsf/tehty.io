package com.erp.backend.repositories;

import com.erp.backend.entities.PurchaseAllocation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface PurchaseAllocationRepository extends JpaRepository<PurchaseAllocation, Long> {

    @Query("SELECT a FROM PurchaseAllocation a JOIN FETCH a.purchaseInvoice WHERE a.project.id = :projectId AND a.tenant.id = :tenantId ORDER BY a.id")
    List<PurchaseAllocation> findByProject(@Param("projectId") Long projectId, @Param("tenantId") Long tenantId);

    @Query("SELECT COUNT(a) FROM PurchaseAllocation a WHERE a.budgetLine.id = :lineId")
    long countByBudgetLine(@Param("lineId") Long lineId);

    @Query("select distinct a.project.id from PurchaseAllocation a where a.tenant.id = :tenantId and a.project is not null and a.billable = true and a.invoice is null")
    List<Long> findProjectIdsWithUnbilled(@Param("tenantId") Long tenantId);

    /** Rows reserved on (or billed by) an invoice; a deleted draft releases them. */
    List<PurchaseAllocation> findByInvoiceId(Long invoiceId);
}
