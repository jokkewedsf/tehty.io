package com.erp.backend.workforce;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AbsenceRepository extends JpaRepository<WorkforceRows.Absence, Long> {

    List<WorkforceRows.Absence> findByTenantId(Long tenantId);

}
