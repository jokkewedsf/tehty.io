package com.erp.backend.imports;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ImportMappingRepository extends JpaRepository<ImportRows.Mapping, Long> {


    List<ImportRows.Mapping> findByTenantIdAndKindOrderByUpdatedAtDesc(Long tenantId, String kind);
}
