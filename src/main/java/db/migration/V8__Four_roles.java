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
 * Two roles become four: owner, office, technician and read-only. Admins become owners and field
 * workers become technicians. The baseline created the role checks without names, so the old checks
 * are looked up by their content (each database names them differently).
 */
public class V8__Four_roles extends BaseJavaMigration {

    private static final String ROLES = "('OWNER','OFFICE','TECHNICIAN','READ_ONLY')";

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        List<String[]> oldChecks = oldRoleChecks(connection);
        try (Statement statement = connection.createStatement()) {
            for (String[] check : oldChecks) {
                statement.execute("alter table " + check[0] + " drop constraint " + quote(check[1]));
            }
            for (String table : List.of("users", "user_invites")) {
                statement.execute("update " + table + " set role = 'OWNER' where role = 'ADMIN'");
                statement.execute("update " + table + " set role = 'TECHNICIAN' where role = 'FIELD_WORKER'");
                statement.execute("alter table " + table + " add constraint ck_" + table + "_role check (role in " + ROLES + ")");
            }
        }
    }

    /** [table, constraint] of every check that lists the old FIELD_WORKER role. */
    private static List<String[]> oldRoleChecks(Connection connection) throws SQLException {
        String sql = """
            select tc.table_name, tc.constraint_name
              from information_schema.table_constraints tc
              join information_schema.check_constraints cc
                on cc.constraint_name = tc.constraint_name
               and cc.constraint_schema = tc.constraint_schema
             where tc.constraint_type = 'CHECK'
               and tc.table_schema = current_schema()
               and cc.check_clause like ?
            """;
        List<String[]> checks = new ArrayList<>();
        try (PreparedStatement query = connection.prepareStatement(sql)) {
            query.setString(1, "%FIELD_WORKER%");
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) checks.add(new String[] {rows.getString(1).toLowerCase(), rows.getString(2)});
            }
        }
        return checks;
    }

    private static String quote(String identifier) {
        return '"' + identifier.replace("\"", "\"\"") + '"';
    }
}
