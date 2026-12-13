package db.migration;

import java.sql.Connection;
import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * Map (Phase 11): coordinates for job sites and customers. geocoded_address is the address the
 * coordinates were looked up for, so a changed address is looked up again; geo_source is AUTO
 * (looked up), MANUAL (a person moved the pin; never overwritten) or FAILED (not found).
 */
public class V25__Map_coordinates extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        try (Statement statement = connection.createStatement()) {
            for (String table : new String[] {"projects", "customers"}) {
                statement.execute("alter table " + table + " add column latitude double precision");
                statement.execute("alter table " + table + " add column longitude double precision");
                statement.execute("alter table " + table + " add column geocoded_address varchar(300)");
                statement.execute("alter table " + table + " add column geo_source varchar(10)");
            }
        }
    }
}
