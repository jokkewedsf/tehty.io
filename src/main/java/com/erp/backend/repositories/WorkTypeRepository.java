package com.erp.backend.repositories;

import com.erp.backend.entities.WorkType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface WorkTypeRepository extends JpaRepository<WorkType, Long> {

    @Query("SELECT w FROM WorkType w WHERE w.tenant.id = :tenantId ORDER BY w.name")
    List<WorkType> findByTenantId(@Param("tenantId") Long tenantId);

    @Query("SELECT w FROM WorkType w WHERE w.id = :id AND w.tenant.id = :tenantId")
    Optional<WorkType> findByIdAndTenantId(@Param("id") Long id, @Param("tenantId") Long tenantId);

    @Query("SELECT w FROM WorkType w WHERE w.tenant.id = :tenantId AND w.code = :code")
    Optional<WorkType> findByTenantIdAndCode(@Param("tenantId") Long tenantId, @Param("code") String code);
}
