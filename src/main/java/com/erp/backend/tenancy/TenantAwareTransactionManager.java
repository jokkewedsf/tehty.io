package com.erp.backend.tenancy;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

import org.hibernate.Session;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Tells PostgreSQL which company the transaction acts for, so row-level security can enforce it.
 * At the start of every transaction it sets {@code app.tenant_id} and {@code app.bypass_rls} on the
 * connection from the thread's {@link TenantScope}. Settings are session-level so lazy loading after
 * the transaction (open-in-view) sees the same company; every new transaction overwrites them, so a
 * pooled connection never carries an earlier request's company into the next one.
 *
 * <p>On other databases (H2 in development) nothing is set; they have no row-level security.
 */
public class TenantAwareTransactionManager extends JpaTransactionManager {

    private volatile Boolean postgres;

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        super.doBegin(transaction, definition);
        EntityManagerHolder holder = (EntityManagerHolder) TransactionSynchronizationManager.getResource(obtainEntityManagerFactory());
        if (holder == null) return;
        TenantScope scope = TenantScope.current();
        holder.getEntityManager().unwrap(Session.class).doWork(connection -> apply(connection, scope));
    }

    private void apply(Connection connection, TenantScope scope) throws SQLException {
        if (postgres == null) {
            postgres = connection.getMetaData().getDatabaseProductName().toLowerCase().contains("postgres");
        }
        if (!postgres) return;
        try (PreparedStatement statement = connection.prepareStatement(
                "select set_config('app.tenant_id', ?, false), set_config('app.bypass_rls', ?, false)")) {
            statement.setString(1, scope.tenantSetting());
            statement.setString(2, scope.bypassSetting());
            statement.execute();
        }
    }
}
