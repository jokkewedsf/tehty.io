package com.erp.backend.clock;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkClockRepository extends JpaRepository<WorkClock.Row, Long> {
    Optional<WorkClock.Row> findByTenantIdAndUserId(Long tenantId, Long userId);
}
