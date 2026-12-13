package com.erp.backend.forms;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface JobFormRepository extends JpaRepository<FormRows.JobForm, Long> {
    List<FormRows.JobForm> findByProjectIdOrderByCreatedAtDesc(Long projectId);
}
