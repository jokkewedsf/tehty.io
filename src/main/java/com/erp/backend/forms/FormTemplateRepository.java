package com.erp.backend.forms;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface FormTemplateRepository extends JpaRepository<FormRows.Template, Long> {
    List<FormRows.Template> findByTenantIdOrderByNameAsc(Long tenantId);
}
