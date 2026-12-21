package db.migration;

import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** When a long-running work clock was last reminded about, so the reminder goes once. */
public class V52__Work_clock_reminder extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        try (Statement statement = context.getConnection().createStatement()) {
            statement.execute("alter table work_clocks add column reminded_at timestamp with time zone");
        }
    }
}
