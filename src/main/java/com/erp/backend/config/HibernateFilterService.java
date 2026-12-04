package com.erp.backend.config;

import jakarta.persistence.EntityManager;
import org.hibernate.Filter;
import org.hibernate.Session;
import org.hibernate.UnknownFilterException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Service to apply Hibernate filters based on tenant context.
 * Call enableTenantFilter() at the beginning of each request to automatically
 * filter all queries by the current tenant.
 */
@Component
public class HibernateFilterService {

    @Autowired
    private EntityManager entityManager;

    /**
     * Enable tenant filter for the current session based on TenantContext.
     * All subsequent queries will be automatically filtered by tenant.
     */
    public void enableTenantFilter() {
        String tenantId = TenantContext.getCurrentTenantId();
        if (tenantId != null && !tenantId.isBlank()) {
            try {
                Long tenantIdLong = Long.parseLong(tenantId);
                Session session = entityManager.unwrap(Session.class);
                if (session.getSessionFactory().getFilterDefinition("tenantFilter") == null) {
                    return;
                }
                Filter filter = session.enableFilter("tenantFilter");
                filter.setParameter("tenantId", tenantIdLong);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Invalid tenant ID format: " + tenantId);
            } catch (UnknownFilterException e) {
                return;
            }
        }
    }

    /**
     * Disable tenant filter for admin operations that need to access all tenants.
     * Use with caution and only for authorized admin operations.
     */
    public void disableTenantFilter() {
        Session session = entityManager.unwrap(Session.class);
        try {
            session.disableFilter("tenantFilter");
        } catch (UnknownFilterException e) {
            // No filter registered; ignore.
        }
    }
}
