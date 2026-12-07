package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Invoice numbers, quote numbers and material codes were unique across all companies, so the
 * second company to send its first invoice (L-1041) hit a database error. They are now unique
 * within each company.
 *
 * The baseline created those constraints without names, and each database names them
 * differently, so this migration looks the names up instead of hard-coding them.
 */
public class V3__Per_company_document_numbers extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        replace(connection, "invoices", "number", "uk_invoice_tenant_number");
        replace(connection, "quotes", "quote_number", "uk_quote_tenant_number");
        replace(connection, "materials", "sku", "uk_material_tenant_sku");
    }

    private static void replace(Connection connection, String table, String column, String newName) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            for (String constraint : singleColumnUniqueConstraints(connection, table, column)) {
                statement.execute("alter table " + table + " drop constraint " + quote(constraint));
            }
            statement.execute("alter table " + table + " add constraint " + newName + " unique (tenant_id, " + column + ")");
        }
    }

    /** Unique constraints on exactly this one column of the table, in the current schema. */
    private static List<String> singleColumnUniqueConstraints(Connection connection, String table, String column) throws SQLException {
        String sql = """
            select tc.constraint_name
              from information_schema.table_constraints tc
              join information_schema.key_column_usage kcu
                on kcu.constraint_name = tc.constraint_name
               and kcu.constraint_schema = tc.constraint_schema
               and kcu.table_name = tc.table_name
             where lower(tc.table_name) = ?
               and tc.constraint_type = 'UNIQUE'
               and tc.table_schema = current_schema()
             group by tc.constraint_name
            having count(*) = 1 and max(lower(kcu.column_name)) = ?
            """;
        List<String> names = new ArrayList<>();
        try (PreparedStatement query = connection.prepareStatement(sql)) {
            query.setString(1, table);
            query.setString(2, column);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) names.add(rows.getString(1));
            }
        }
        if (names.isEmpty()) {
            throw new IllegalStateException("No unique constraint found on " + table + "." + column);
        }
        return names;
    }

    private static String quote(String identifier) {
        return '"' + identifier.replace("\"", "\"\"") + '"';
    }
}
