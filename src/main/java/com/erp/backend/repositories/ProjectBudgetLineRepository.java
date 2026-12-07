package com.erp.backend.repositories;

import com.erp.backend.entities.ProjectBudgetLine;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ProjectBudgetLineRepository extends JpaRepository<ProjectBudgetLine, Long> {

    @Query("SELECT l FROM ProjectBudgetLine l WHERE l.project.id = :projectId AND l.tenant.id = :tenantId ORDER BY l.code, l.id")
    List<ProjectBudgetLine> findByProject(@Param("projectId") Long projectId, @Param("tenantId") Long tenantId);

    @Query("SELECT l FROM ProjectBudgetLine l WHERE l.id = :id AND l.project.id = :projectId AND l.tenant.id = :tenantId")
    Optional<ProjectBudgetLine> findInProject(@Param("id") Long id, @Param("projectId") Long projectId, @Param("tenantId") Long tenantId);
}
