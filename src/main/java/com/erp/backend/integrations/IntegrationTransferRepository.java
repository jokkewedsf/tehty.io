package com.erp.backend.integrations;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface IntegrationTransferRepository extends JpaRepository<IntegrationRows.Transfer, Long> {

    List<IntegrationRows.Transfer> findTop200ByTenantIdOrderByCreatedAtDescIdDesc(Long tenantId);

    boolean existsByTenantIdAndProviderAndEntityTypeAndEntityIdAndStatus(Long tenantId, String provider, String entityType, Long entityId, String status);
}
