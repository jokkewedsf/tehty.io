package com.erp.backend.jobs;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface JobContactRepository extends JpaRepository<JobRows.Contact, Long> {
    List<JobRows.Contact> findByProjectIdOrderByPositionAscIdAsc(Long projectId);

    List<JobRows.Contact> findByProjectIdIn(java.util.Collection<Long> projectIds);
}
