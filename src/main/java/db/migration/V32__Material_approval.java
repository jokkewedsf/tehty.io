package db.migration;

import java.sql.Connection;
import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** Materials added in the field wait for the office's approval; existing materials count as approved. */
public class V32__Material_approval extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        try (Statement statement = connection.createStatement()) {
            statement.execute("alter table materials add column approved boolean default true not null");
            statement.execute("alter table materials add column created_by_name varchar(160)");
        }
    }
}
