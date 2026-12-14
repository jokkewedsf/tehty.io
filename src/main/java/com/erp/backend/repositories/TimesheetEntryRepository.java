package com.erp.backend.repositories;

import com.erp.backend.entities.TimesheetEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface TimesheetEntryRepository extends JpaRepository<TimesheetEntry, Long> {
    @Query("SELECT t FROM TimesheetEntry t WHERE t.id = :id AND t.tenant.id = :tenantId")
    Optional<TimesheetEntry> findByIdAndTenantId(@Param("id") Long id, @Param("tenantId") Long tenantId);

    @Query("SELECT t FROM TimesheetEntry t WHERE t.user.id = :userId AND t.tenant.id = :tenantId ORDER BY t.workDate DESC")
    List<TimesheetEntry> findByUserAndTenant(@Param("userId") Long userId, @Param("tenantId") Long tenantId);

    @Query("SELECT t FROM TimesheetEntry t WHERE t.user.id = :userId AND t.workDate = :workDate AND t.tenant.id = :tenantId")
    List<TimesheetEntry> findByUserAndDate(@Param("userId") Long userId, @Param("workDate") LocalDate workDate, @Param("tenantId") Long tenantId);

    @Query("SELECT t FROM TimesheetEntry t WHERE t.workDate >= :startDate AND t.workDate <= :endDate AND t.user.id = :userId AND t.tenant.id = :tenantId")
    List<TimesheetEntry> findByUserAndDateRange(@Param("userId") Long userId, @Param("startDate") LocalDate startDate, @Param("endDate") LocalDate endDate, @Param("tenantId") Long tenantId);

    @Query("SELECT t FROM TimesheetEntry t WHERE t.project.id = :projectId AND t.tenant.id = :tenantId ORDER BY t.workDate DESC")
    List<TimesheetEntry> findByProjectAndTenant(@Param("projectId") Long projectId, @Param("tenantId") Long tenantId);

    @Query("SELECT t FROM TimesheetEntry t WHERE t.tenant.id = :tenantId")
    List<TimesheetEntry> findByTenantId(@Param("tenantId") Long tenantId);

    @Query("SELECT COUNT(t) FROM TimesheetEntry t WHERE t.budgetLine.id = :lineId")
    long countByBudgetLine(@Param("lineId") Long lineId);

    @Query("SELECT t FROM TimesheetEntry t JOIN FETCH t.user JOIN FETCH t.project LEFT JOIN FETCH t.workType "
        + "WHERE t.tenant.id = :tenantId AND t.workDate >= :startDate AND t.workDate <= :endDate "
        + "ORDER BY t.workDate, t.startTime")
    List<TimesheetEntry> findByTenantAndDateRange(@Param("tenantId") Long tenantId, @Param("startDate") LocalDate startDate,
                                                  @Param("endDate") LocalDate endDate);

    /** Jobs that have hours not yet invoiced or marked billed elsewhere. */
    @Query("select distinct t.project.id from TimesheetEntry t where t.tenant.id = :tenantId and t.project is not null and t.invoice is null and t.billedOutside = false")
    List<Long> findProjectIdsWithUnbilled(@Param("tenantId") Long tenantId);

    /** Rows reserved on (or billed by) an invoice; a deleted draft releases them. */
    List<TimesheetEntry> findByInvoiceId(Long invoiceId);
}
