package com.erp.backend.imports;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ImportBatchRepository extends JpaRepository<ImportRows.Batch, Long> {
    List<ImportRows.Batch> findTop50ByTenantIdOrderByCreatedAtDesc(Long tenantId);


}
