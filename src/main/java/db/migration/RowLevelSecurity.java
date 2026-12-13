package db.migration;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Helper for migrations: protects a table with the company isolation policy (see
 * V10__Row_level_security). Does nothing on databases other than PostgreSQL.
 * Not a migration itself: Flyway only runs classes named V&lt;n&gt;__...
 */
final class RowLevelSecurity {

    static final String BYPASS = "current_setting('app.bypass_rls', true) = 'on'";
    static final String CURRENT_TENANT = "nullif(current_setting('app.tenant_id', true), '')::bigint";

    private RowLevelSecurity() {
    }

    static boolean isPostgres(Connection connection) throws SQLException {
        return connection.getMetaData().getDatabaseProductName().toLowerCase().contains("postgres");
    }

    /** Rows of the current company only; null tenant_id rows only across companies (platform rows). */
    static void byTenantColumn(Statement statement, String table) throws SQLException {
        protect(statement, table, "tenant_id = " + CURRENT_TENANT);
    }

    static void protect(Statement statement, String table, String rule) throws SQLException {
        String condition = "(" + BYPASS + " or " + rule + ")";
        statement.execute("alter table " + table + " enable row level security");
        statement.execute("alter table " + table + " force row level security");
        statement.execute("create policy tenant_isolation on " + table + " using " + condition + " with check " + condition);
    }
}
