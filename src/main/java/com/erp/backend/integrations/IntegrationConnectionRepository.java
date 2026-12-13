package com.erp.backend.integrations;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface IntegrationConnectionRepository extends JpaRepository<IntegrationRows.Connection, Long> {

    List<IntegrationRows.Connection> findByTenantId(Long tenantId);

    Optional<IntegrationRows.Connection> findByTenantIdAndProvider(Long tenantId, String provider);
}
