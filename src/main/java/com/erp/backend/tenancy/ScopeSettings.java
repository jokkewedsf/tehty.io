package com.erp.backend.tenancy;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

import org.hibernate.Session;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Writes a {@link TenantScope} into PostgreSQL session settings, read by the row-level security policies. */
final class ScopeSettings {

    private ScopeSettings() {
    }

    static void apply(Connection connection, TenantScope scope) throws SQLException {
        if (!connection.getMetaData().getDatabaseProductName().toLowerCase().contains("postgres")) return;
        try (PreparedStatement statement = connection.prepareStatement(
                "select set_config('app.tenant_id', ?, false), set_config('app.bypass_rls', ?, false)")) {
            statement.setString(1, scope.tenantSetting());
            statement.setString(2, scope.bypassSetting());
            statement.execute();
        }
    }

    /** Applies the scope to the connections of the transaction running on this thread, if any. */
    static void applyToCurrentTransaction(TenantScope scope) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) return;
        for (Object resource : TransactionSynchronizationManager.getResourceMap().values()) {
            if (resource instanceof EntityManagerHolder holder && holder.getEntityManager().isOpen()) {
                holder.getEntityManager().unwrap(Session.class).doWork(connection -> apply(connection, scope));
            }
        }
    }
}
