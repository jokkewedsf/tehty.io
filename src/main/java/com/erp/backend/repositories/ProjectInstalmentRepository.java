package com.erp.backend.repositories;

import com.erp.backend.entities.ProjectInstalment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ProjectInstalmentRepository extends JpaRepository<ProjectInstalment, Long> {

    @Query("SELECT i FROM ProjectInstalment i WHERE i.project.id = :projectId AND i.tenant.id = :tenantId ORDER BY i.position, i.id")
    List<ProjectInstalment> findByProject(@Param("projectId") Long projectId, @Param("tenantId") Long tenantId);

    @Query("SELECT i FROM ProjectInstalment i WHERE i.id = :id AND i.project.id = :projectId AND i.tenant.id = :tenantId")
    Optional<ProjectInstalment> findInProject(@Param("id") Long id, @Param("projectId") Long projectId, @Param("tenantId") Long tenantId);
}
