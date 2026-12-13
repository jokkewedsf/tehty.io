package com.erp.backend.jobs;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface JobComplaintRepository extends JpaRepository<JobRows.Complaint, Long> {
    List<JobRows.Complaint> findByProjectIdOrderByCreatedAtDesc(Long projectId);

    List<JobRows.Complaint> findByProjectIdIn(java.util.Collection<Long> projectIds);
}
