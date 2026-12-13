package com.erp.backend.surveys;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SurveyRepository extends JpaRepository<SurveyRows, Long> {

    List<SurveyRows> findByProjectIdOrderByCreatedAtDesc(Long projectId);

    List<SurveyRows> findByTenantIdOrderByCreatedAtDesc(Long tenantId);

    Optional<SurveyRows> findByTokenHash(String tokenHash);
}
