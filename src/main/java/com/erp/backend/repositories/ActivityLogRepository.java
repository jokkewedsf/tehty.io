package com.erp.backend.repositories;

import com.erp.backend.entities.ActivityLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ActivityLogRepository extends JpaRepository<ActivityLog, Long> {
    @Query("SELECT a FROM ActivityLog a WHERE a.entityType = :entityType AND a.entityId = :entityId AND a.tenant.id = :tenantId ORDER BY a.createdAt DESC")
    List<ActivityLog> findByEntityAndTenant(@Param("entityType") String entityType, @Param("entityId") Long entityId, @Param("tenantId") Long tenantId);

    @Query("SELECT a FROM ActivityLog a WHERE a.tenant.id = :tenantId ORDER BY a.createdAt DESC LIMIT 50")
    List<ActivityLog> findRecentByTenant(@Param("tenantId") Long tenantId);
}
