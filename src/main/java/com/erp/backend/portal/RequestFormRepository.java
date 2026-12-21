package com.erp.backend.portal;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RequestFormRepository extends JpaRepository<PortalRows.Form, Long> {
    Optional<PortalRows.Form> findByTenantId(Long tenantId);

    Optional<PortalRows.Form> findByFormKey(String formKey);
}
