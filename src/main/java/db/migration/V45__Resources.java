package db.migration;

import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** Kalusto: equipment and vehicles, booked on jobs for days, so two jobs do not count on the same lift. */
public class V45__Resources extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        try (Statement statement = context.getConnection().createStatement()) {
            statement.execute("""
                create table resources (
                    id bigserial primary key,
                    tenant_id bigint not null references tenants(id),
                    name varchar(120) not null,
                    kind varchar(12) not null,
                    identifier varchar(40),
                    notes varchar(1000),
                    active boolean not null default true,
                    created_at timestamp(6) not null
                )""");
            statement.execute("""
                create table resource_bookings (
                    id bigserial primary key,
                    tenant_id bigint not null references tenants(id),
                    resource_id bigint not null references resources(id) on delete cascade,
                    project_id bigint not null references projects(id) on delete cascade,
                    start_date date not null,
                    end_date date not null,
                    note varchar(300),
                    created_by_name varchar(120),
                    created_at timestamp(6) not null
                )""");
            statement.execute("create index ix_resource_bookings_resource on resource_bookings (resource_id, start_date)");
            if (RowLevelSecurity.isPostgres(context.getConnection())) {
                RowLevelSecurity.byTenantColumn(statement, "resources");
                RowLevelSecurity.byTenantColumn(statement, "resource_bookings");
            }
        }
    }
}
