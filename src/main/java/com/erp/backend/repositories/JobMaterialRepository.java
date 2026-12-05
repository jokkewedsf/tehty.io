package com.erp.backend.repositories;

import com.erp.backend.entities.JobMaterial;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface JobMaterialRepository extends JpaRepository<JobMaterial, Long> {
    @Query("SELECT j FROM JobMaterial j WHERE j.project.id = :projectId AND j.tenant.id = :tenantId")
    List<JobMaterial> findByProjectAndTenant(@Param("projectId") Long projectId, @Param("tenantId") Long tenantId);
}
