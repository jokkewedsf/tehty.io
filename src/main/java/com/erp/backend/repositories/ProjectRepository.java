package com.erp.backend.repositories;

import com.erp.backend.entities.Project;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ProjectRepository extends JpaRepository<Project, Long> {
    @Query("SELECT p FROM Project p WHERE p.id = :id AND p.tenant.id = :tenantId")
    Optional<Project> findByIdAndTenantId(@Param("id") Long id, @Param("tenantId") Long tenantId);

    @Query("SELECT p FROM Project p WHERE p.tenant.id = :tenantId")
    List<Project> findByTenantId(@Param("tenantId") Long tenantId);

    java.util.Optional<Project> findByComplaintTokenHash(String complaintTokenHash);
}
