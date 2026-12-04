package com.erp.backend.config;

import org.springframework.stereotype.Component;

/**
 * Tenant filter event listener placeholder.
 * Actual tenant filtering is handled via Hibernate @Filter annotations on entities.
 */
@Component
public class TenantFilterEventListener {
    // Tenant filtering is transparently applied via Hibernate Filter annotations
    // This class can be extended for future event handling needs
}
