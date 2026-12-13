package com.erp.backend.jobs;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface JobDiaryRepository extends JpaRepository<JobRows.DiaryEntry, Long> {
    List<JobRows.DiaryEntry> findByProjectIdOrderByEntryDateDesc(Long projectId);

    List<JobRows.DiaryEntry> findByProjectIdIn(java.util.Collection<Long> projectIds);

    java.util.Optional<JobRows.DiaryEntry> findByProjectIdAndEntryDate(Long projectId, java.time.LocalDate entryDate);
}
