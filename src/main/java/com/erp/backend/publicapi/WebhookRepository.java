package com.erp.backend.publicapi;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface WebhookRepository extends JpaRepository<WebhookRows.Hook, Long> {

    List<WebhookRows.Hook> findByTenantIdOrderByCreatedAtDesc(Long tenantId);

    List<WebhookRows.Hook> findByTenantIdAndActiveTrue(Long tenantId);
}
