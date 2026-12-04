package com.erp.backend.repositories;

import com.erp.backend.entities.WorkPhase;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface WorkPhaseRepository extends JpaRepository<WorkPhase, Long> {
    @Query("SELECT w FROM WorkPhase w WHERE w.id = :id AND w.project.tenant.id = :tenantId")
    Optional<WorkPhase> findByIdAndTenantId(@Param("id") Long id, @Param("tenantId") Long tenantId);

    @Query("SELECT w FROM WorkPhase w WHERE w.project.tenant.id = :tenantId")
    List<WorkPhase> findByTenantId(@Param("tenantId") Long tenantId);
}
