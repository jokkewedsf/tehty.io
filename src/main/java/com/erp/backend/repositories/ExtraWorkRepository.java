package com.erp.backend.repositories;

import com.erp.backend.entities.ExtraWork;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ExtraWorkRepository extends JpaRepository<ExtraWork, Long> {

    @Query("SELECT w FROM ExtraWork w WHERE w.project.id = :projectId AND w.tenant.id = :tenantId ORDER BY w.createdAt, w.id")
    List<ExtraWork> findByProject(@Param("projectId") Long projectId, @Param("tenantId") Long tenantId);

    @Query("SELECT w FROM ExtraWork w WHERE w.id = :id AND w.project.id = :projectId AND w.tenant.id = :tenantId")
    Optional<ExtraWork> findInProject(@Param("id") Long id, @Param("projectId") Long projectId, @Param("tenantId") Long tenantId);

    @Query("SELECT w FROM ExtraWork w JOIN FETCH w.project p JOIN FETCH w.tenant WHERE w.approvalToken = :token")
    Optional<ExtraWork> findByApprovalToken(@Param("token") String token);

    @Query("select distinct w.project.id from ExtraWork w where w.tenant.id = :tenantId and w.invoice is null and w.status = com.erp.backend.enums.ExtraWorkStatus.APPROVED")
    List<Long> findProjectIdsWithUnbilled(@Param("tenantId") Long tenantId);

    /** Rows reserved on (or billed by) an invoice; a deleted draft releases them. */
    List<ExtraWork> findByInvoiceId(Long invoiceId);
}
