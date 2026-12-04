package com.erp.backend.config;

import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

/**
 * Configures Hibernate for optimal tenant isolation and performance.
 * Tenant filtering is enforced at the repository query level for clarity and control.
 */
@Configuration
public class HibernateFilterConfig implements HibernatePropertiesCustomizer {

    @Override
    public void customize(Map<String, Object> hibernateProperties) {
        // Hibernate batch processing for bulk operations
        hibernateProperties.put("hibernate.jdbc.batch_size", 20);
        hibernateProperties.put("hibernate.order_inserts", true);
        hibernateProperties.put("hibernate.order_updates", true);
        hibernateProperties.put("hibernate.jdbc.batch_versioned_data", true);
        
        // Format SQL for debugging
        hibernateProperties.put("hibernate.format_sql", true);
        hibernateProperties.put("hibernate.use_sql_comments", true);
    }
}
