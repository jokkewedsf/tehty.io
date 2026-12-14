package db.migration;

import java.sql.Connection;
import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** A job's business division (toimiala) and calendar category, both from the company settings. */
public class V34__Job_division_and_category extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        try (Statement statement = context.getConnection().createStatement()) {
            statement.execute("alter table projects add column division varchar(60)");
            statement.execute("alter table projects add column category varchar(40)");
        }
    }
}
