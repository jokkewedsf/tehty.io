package db.migration;

import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** Shared construction sites for the monthly report to the Tax Administration, and workers' tax numbers. */
public class V38__Construction_reporting extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        try (Statement statement = context.getConnection().createStatement()) {
            statement.execute("""
                create table construction_sites (
                    id bigserial primary key,
                    tenant_id bigint not null references tenants(id),
                    project_id bigint not null references projects(id) on delete cascade,
                    data text not null,
                    updated_at timestamp(6) not null,
                    constraint uk_construction_site_project unique (project_id)
                )""");
            statement.execute("alter table employee_pay add column tax_number varchar(12)");
            if (RowLevelSecurity.isPostgres(context.getConnection())) {
                RowLevelSecurity.byTenantColumn(statement, "construction_sites");
            }
        }
    }
}
