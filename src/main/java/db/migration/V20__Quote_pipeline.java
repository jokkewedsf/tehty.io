package db.migration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * The quote pipeline: requests (tarjouspyynnöt) as a new status, an owner, follow-up date, source,
 * the customer's description and why a quote was lost.
 */
public class V20__Quote_pipeline extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        try (Statement statement = connection.createStatement()) {
            for (String name : statusChecks(connection)) statement.execute("alter table quotes drop constraint \"" + name + "\"");
            statement.execute("alter table quotes add constraint ck_quotes_status check (status in ('REQUEST','DRAFT','SENT','ACCEPTED','REJECTED','ARCHIVED'))");
            statement.execute("alter table quotes add column owner_id bigint references users (id) on delete set null");
            statement.execute("alter table quotes add column follow_up_date date");
            statement.execute("alter table quotes add column source varchar(60)");
            statement.execute("alter table quotes add column request_description varchar(4000)");
            statement.execute("alter table quotes add column lost_reason varchar(300)");
            statement.execute("alter table quotes add column decided_at timestamp(6)");
        }
    }

    /** The check constraints on quotes.status (named by the database when the table was made). */
    private static List<String> statusChecks(Connection connection) throws Exception {
        String sql = RowLevelSecurity.isPostgres(connection)
            ? "select conname from pg_constraint where conrelid = 'quotes'::regclass and contype = 'c' and pg_get_constraintdef(oid) ilike '%status%'"
            : "select tc.constraint_name from information_schema.table_constraints tc join information_schema.check_constraints cc "
                + "on cc.constraint_name = tc.constraint_name and cc.constraint_schema = tc.constraint_schema "
                + "where lower(tc.table_name) = 'quotes' and tc.constraint_type = 'CHECK' and lower(cc.check_clause) like '%status%'";
        List<String> names = new ArrayList<>();
        try (PreparedStatement query = connection.prepareStatement(sql); ResultSet rows = query.executeQuery()) {
            while (rows.next()) names.add(rows.getString(1));
        }
        return names;
    }
}
