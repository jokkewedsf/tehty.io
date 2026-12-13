package com.erp.backend.jobs;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface JobSignoffRepository extends JpaRepository<JobRows.Signoff, Long> {
    List<JobRows.Signoff> findByProjectIdOrderBySignedAtDesc(Long projectId);

    List<JobRows.Signoff> findByProjectIdIn(java.util.Collection<Long> projectIds);
}
