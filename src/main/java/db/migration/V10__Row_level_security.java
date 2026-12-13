package db.migration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * Row-level security: PostgreSQL itself refuses rows of other companies, even if application code
 * forgets a filter. Each request's company comes from the session setting app.tenant_id (see
 * TenantAwareTransactionManager); app.bypass_rls = 'on' is for code that looks across companies on
 * purpose (login, portal links, platform administration, migrations).
 *
 * <p>FORCE makes the policies apply to the table owner too, which is the user the application
 * connects as. Superusers always bypass row-level security, so the application must not connect as one.
 * Tables added later need their own policy in their migration; RowLevelSecurityTest checks this.
 *
 * <p>PostgreSQL only: H2 (development) has no row-level security.
 */
public class V10__Row_level_security extends BaseJavaMigration {

    static final String BYPASS = "current_setting('app.bypass_rls', true) = 'on'";
    static final String CURRENT_TENANT = "nullif(current_setting('app.tenant_id', true), '')::bigint";

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        if (!connection.getMetaData().getDatabaseProductName().toLowerCase().contains("postgres")) return;
        try (Statement statement = connection.createStatement()) {
            for (String table : tablesWithTenantColumn(connection)) {
                protect(statement, table, "tenant_id = " + CURRENT_TENANT);
            }
            protect(statement, "tenants", "id = " + CURRENT_TENANT);
            // Child rows without their own tenant_id belong to their parent's company. The parent
            // table's own policy applies inside the subquery.
            protect(statement, "invoice_lines", "exists (select 1 from invoices parent where parent.id = invoice_id)");
            protect(statement, "work_phases", "exists (select 1 from projects parent where parent.id = project_id)");
        }
    }

    private static void protect(Statement statement, String table, String rule) throws SQLException {
        String condition = "(" + BYPASS + " or " + rule + ")";
        statement.execute("alter table " + table + " enable row level security");
        statement.execute("alter table " + table + " force row level security");
        statement.execute("create policy tenant_isolation on " + table + " using " + condition + " with check " + condition);
    }

    private static List<String> tablesWithTenantColumn(Connection connection) throws SQLException {
        List<String> tables = new ArrayList<>();
        try (PreparedStatement query = connection.prepareStatement("""
                select c.table_name from information_schema.columns c
                  join information_schema.tables t on t.table_name = c.table_name and t.table_schema = c.table_schema
                 where c.table_schema = current_schema() and c.column_name = 'tenant_id' and t.table_type = 'BASE TABLE'
                 order by c.table_name
                """);
             ResultSet rows = query.executeQuery()) {
            while (rows.next()) tables.add(rows.getString(1));
        }
        return tables;
    }
}
