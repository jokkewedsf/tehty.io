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

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        if (!RowLevelSecurity.isPostgres(connection)) return;
        try (Statement statement = connection.createStatement()) {
            for (String table : tablesWithTenantColumn(connection)) {
                RowLevelSecurity.byTenantColumn(statement, table);
            }
            RowLevelSecurity.protect(statement, "tenants", "id = " + RowLevelSecurity.CURRENT_TENANT);
            // Child rows without their own tenant_id belong to their parent's company. The parent
            // table's own policy applies inside the subquery.
            RowLevelSecurity.protect(statement, "invoice_lines", "exists (select 1 from invoices parent where parent.id = invoice_id)");
            RowLevelSecurity.protect(statement, "work_phases", "exists (select 1 from projects parent where parent.id = project_id)");
        }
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
