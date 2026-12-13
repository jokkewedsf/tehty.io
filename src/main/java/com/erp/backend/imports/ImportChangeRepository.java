package com.erp.backend.imports;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ImportChangeRepository extends JpaRepository<ImportRows.Change, Long> {

    List<ImportRows.Change> findByBatchIdOrderByIdDesc(Long batchId);

}
