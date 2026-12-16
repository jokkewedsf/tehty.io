package db.migration;

import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** Varasto: stock locations (the warehouse, each van), stock per location, and a log of every movement. */
public class V46__Stock extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        try (Statement statement = context.getConnection().createStatement()) {
            statement.execute("""
                create table stock_locations (
                    id bigserial primary key,
                    tenant_id bigint not null references tenants(id),
                    name varchar(80) not null,
                    active boolean not null default true,
                    created_at timestamp(6) not null
                )""");
            statement.execute("""
                create table material_stock (
                    id bigserial primary key,
                    tenant_id bigint not null references tenants(id),
                    material_id bigint not null references materials(id) on delete cascade,
                    location_id bigint not null references stock_locations(id) on delete cascade,
                    quantity numeric(12,2) not null,
                    constraint uk_material_stock unique (material_id, location_id)
                )""");
            statement.execute("""
                create table stock_movements (
                    id bigserial primary key,
                    tenant_id bigint not null references tenants(id),
                    material_id bigint not null references materials(id) on delete cascade,
                    location_id bigint references stock_locations(id) on delete set null,
                    quantity numeric(12,2) not null,
                    kind varchar(10) not null,
                    project_id bigint references projects(id) on delete set null,
                    note varchar(300),
                    created_by_name varchar(120),
                    created_at timestamp(6) not null
                )""");
            statement.execute("create index ix_stock_movements_material on stock_movements (material_id, created_at)");
            if (RowLevelSecurity.isPostgres(context.getConnection())) {
                RowLevelSecurity.byTenantColumn(statement, "stock_locations");
                RowLevelSecurity.byTenantColumn(statement, "material_stock");
                RowLevelSecurity.byTenantColumn(statement, "stock_movements");
            }
        }
    }
}
