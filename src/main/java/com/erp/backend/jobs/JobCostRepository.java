package com.erp.backend.jobs;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface JobCostRepository extends JpaRepository<JobRows.Cost, Long> {
    List<JobRows.Cost> findByProjectIdOrderByCostDateDescIdDesc(Long projectId);

    List<JobRows.Cost> findByProjectIdIn(java.util.Collection<Long> projectIds);
}
