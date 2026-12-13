package com.erp.backend.tenancy;

import java.sql.Connection;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.springframework.jdbc.datasource.DelegatingDataSource;

/**
 * Applies the thread's {@link TenantScope} to every connection taken from the pool, so queries that
 * run outside a transaction (Spring Data query methods, JdbcTemplate) never inherit the settings an
 * earlier request left on a pooled connection. TenantAwareTransactionManager applies the scope again
 * at each transaction start, for connections held across a request (open-in-view).
 */
public class TenantScopedDataSource extends DelegatingDataSource {

    public TenantScopedDataSource(DataSource target) {
        super(target);
    }

    @Override
    public Connection getConnection() throws SQLException {
        return scoped(super.getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return scoped(super.getConnection(username, password));
    }

    private Connection scoped(Connection connection) throws SQLException {
        try {
            apply(connection, TenantScope.current());
            return connection;
        } catch (SQLException | RuntimeException e) {
            connection.close();
            throw e;
        }
    }

    private static void apply(Connection connection, TenantScope scope) throws SQLException {
        boolean autoCommit = connection.getAutoCommit();
        ScopeSettings.apply(connection, scope);
        // Outside autocommit the select opened a transaction; end it so the caller starts clean.
        if (!autoCommit) connection.commit();
    }
}
