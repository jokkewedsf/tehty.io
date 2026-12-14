package com.erp.backend.workforce;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ExpenseRepository extends JpaRepository<WorkforceRows.Expense, Long> {

    List<WorkforceRows.Expense> findByTenantId(Long tenantId);

}
