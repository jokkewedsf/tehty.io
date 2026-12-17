package db.migration;

import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** Työsuhteen alkupäivä: decides when a worker earns the longer holiday rate (a year of employment by 31 March). */
public class V48__Employment_start extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        try (Statement statement = context.getConnection().createStatement()) {
            statement.execute("alter table employee_pay add column employment_start date");
        }
    }
}
