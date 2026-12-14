package com.erp.backend.publicapi;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ApiKeyRepository extends JpaRepository<ApiKeyRows, Long> {

    List<ApiKeyRows> findByTenantIdOrderByCreatedAtDesc(Long tenantId);

    Optional<ApiKeyRows> findByKeyHash(String keyHash);
}
