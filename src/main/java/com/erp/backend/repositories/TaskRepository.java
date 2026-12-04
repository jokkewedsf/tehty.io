package com.erp.backend.repositories;

import com.erp.backend.entities.Task;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface TaskRepository extends JpaRepository<Task, Long> {
    @Query("SELECT t FROM Task t WHERE t.id = :id AND t.tenant.id = :tenantId")
    Optional<Task> findByIdAndTenantId(@Param("id") Long id, @Param("tenantId") Long tenantId);

    @Query("SELECT t FROM Task t WHERE t.tenant.id = :tenantId ORDER BY t.dueDate ASC")
    List<Task> findByTenantId(@Param("tenantId") Long tenantId);

    @Query("SELECT t FROM Task t WHERE t.assignee.id = :userId AND t.tenant.id = :tenantId ORDER BY t.dueDate ASC")
    List<Task> findByAssigneeAndTenant(@Param("userId") Long userId, @Param("tenantId") Long tenantId);

    @Query("SELECT t FROM Task t WHERE t.project.id = :projectId AND t.tenant.id = :tenantId")
    List<Task> findByProjectAndTenant(@Param("projectId") Long projectId, @Param("tenantId") Long tenantId);

    @Query("SELECT t FROM Task t WHERE t.dueDate < CURRENT_DATE AND t.status != 'COMPLETED' AND t.tenant.id = :tenantId")
    List<Task> findOverdue(@Param("tenantId") Long tenantId);
}
