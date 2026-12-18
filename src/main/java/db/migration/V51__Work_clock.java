package db.migration;

import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** Työaikakello: each person's running time entry (job, work type, start, pauses), kept on the server so it survives a phone switch. */
public class V51__Work_clock extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        try (Statement statement = context.getConnection().createStatement()) {
            statement.execute("""
                create table work_clocks (
                    id bigserial primary key,
                    tenant_id bigint not null references tenants(id),
                    user_id bigint not null unique,
                    project_id bigint not null,
                    work_type_id bigint not null,
                    started_at timestamp with time zone not null,
                    paused_minutes integer not null default 0,
                    pause_started_at timestamp with time zone
                )""");
            if (RowLevelSecurity.isPostgres(context.getConnection())) {
                RowLevelSecurity.byTenantColumn(statement, "work_clocks");
            }
        }
    }
}
