package com.erp.backend.jobs;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface JobFileRepository extends JpaRepository<JobRows.File, Long> {

    /** A file without its bytes, for lists. */
    record Info(Long id, Long projectId, Long complaintId, String folder, String fileName, String contentType, long sizeBytes,
                String uploadedByName, java.time.Instant createdAt) {
    }

    @Query("""
        select new com.erp.backend.jobs.JobFileRepository$Info(f.id, f.projectId, f.complaintId, f.folder, f.fileName,
               f.contentType, f.sizeBytes, f.uploadedByName, f.createdAt)
          from JobFile f where f.projectId = :projectId order by f.folder, f.createdAt desc""")
    List<Info> listOf(@Param("projectId") Long projectId);

    @Query("select count(f) from JobFile f where f.projectId in :projectIds")
    long countIn(@Param("projectIds") Collection<Long> projectIds);

    @Query("select coalesce(sum(f.sizeBytes), 0) from JobFile f where f.tenantId = :tenantId")
    long totalBytes(@Param("tenantId") Long tenantId);
}
