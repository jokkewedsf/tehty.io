package com.erp.backend.workforce;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RatesRepository extends JpaRepository<WorkforceRows.Rates, Long> {

    List<WorkforceRows.Rates> findByTenantId(Long tenantId);

    Optional<WorkforceRows.Rates> findFirstByTenantId(Long tenantId);
}
