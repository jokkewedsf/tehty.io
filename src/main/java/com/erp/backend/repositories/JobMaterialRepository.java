package com.erp.backend.repositories;

import com.erp.backend.entities.JobMaterial;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface JobMaterialRepository extends JpaRepository<JobMaterial, Long> {
    @Query("SELECT j FROM JobMaterial j WHERE j.project.id = :projectId AND j.tenant.id = :tenantId")
    List<JobMaterial> findByProjectAndTenant(@Param("projectId") Long projectId, @Param("tenantId") Long tenantId);

    @Query("SELECT m FROM JobMaterial m WHERE m.id = :id AND m.tenant.id = :tenantId")
    java.util.Optional<JobMaterial> findByIdAndTenantId(@Param("id") Long id, @Param("tenantId") Long tenantId);

    @Query("SELECT COUNT(m) FROM JobMaterial m WHERE m.budgetLine.id = :lineId")
    long countByBudgetLine(@Param("lineId") Long lineId);

    @Query("select distinct m.project.id from JobMaterial m where m.tenant.id = :tenantId and m.invoice is null and m.billedOutside = false")
    List<Long> findProjectIdsWithUnbilled(@Param("tenantId") Long tenantId);

    /** Rows reserved on (or billed by) an invoice; a deleted draft releases them. */
    List<JobMaterial> findByInvoiceId(Long invoiceId);

    /** Job rows that use a material, for merging a duplicate material into another. */
    List<JobMaterial> findByMaterialId(Long materialId);
}
