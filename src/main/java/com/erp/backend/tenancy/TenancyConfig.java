package com.erp.backend.tenancy;

import javax.sql.DataSource;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.transaction.TransactionManagerCustomizers;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
public class TenancyConfig {

    /** Wraps the connection pool so every connection carries the current company (row-level security). */
    @Bean
    static BeanPostProcessor tenantScopedDataSource() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String name) {
                return bean instanceof DataSource dataSource && !(bean instanceof TenantScopedDataSource)
                    ? new TenantScopedDataSource(dataSource) : bean;
            }
        };
    }

    /** Replaces Spring Boot's JpaTransactionManager with one that passes the company to PostgreSQL. */
    @Bean
    public PlatformTransactionManager transactionManager(ObjectProvider<TransactionManagerCustomizers> customizers) {
        TenantAwareTransactionManager manager = new TenantAwareTransactionManager();
        customizers.ifAvailable(each -> each.customize(manager));
        return manager;
    }
}
