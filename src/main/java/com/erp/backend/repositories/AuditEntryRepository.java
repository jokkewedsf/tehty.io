package com.erp.backend.repositories;

import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import com.erp.backend.entities.AuditEntry;

public interface AuditEntryRepository extends JpaRepository<AuditEntry, Long> {

    List<AuditEntry> findByTenantIdOrderByCreatedAtDescIdDesc(Long tenantId, Pageable page);

    List<AuditEntry> findByTenantIdIsNullOrderByCreatedAtDescIdDesc(Pageable page);
}
