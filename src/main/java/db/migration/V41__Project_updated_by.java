package db.migration;

import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** Who last changed a job, shown as "Muokattu 21.9.2026 klo 14.24 – Nimi" on the job page. */
public class V41__Project_updated_by extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        try (Statement statement = context.getConnection().createStatement()) {
            statement.execute("alter table projects add column updated_by_name varchar(120)");
        }
    }
}
