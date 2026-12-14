package com.erp.backend.workforce;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PayRepository extends JpaRepository<WorkforceRows.Pay, Long> {

    List<WorkforceRows.Pay> findByTenantId(Long tenantId);

    Optional<WorkforceRows.Pay> findByUserIdAndTenantId(Long userId, Long tenantId);
}
