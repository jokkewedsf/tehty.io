package db.migration;

import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** Monitoring: requests per company per day, and server errors grouped by cause (Ylläpito > Seuranta). */
public class V35__Usage_and_errors extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        try (Statement statement = context.getConnection().createStatement()) {
            statement.execute("""
                create table tenant_usage_daily (
                    id bigserial primary key,
                    tenant_id bigint not null references tenants(id),
                    usage_date date not null,
                    requests integer not null default 0,
                    api_requests integer not null default 0,
                    errors integer not null default 0,
                    slow_requests integer not null default 0,
                    total_millis bigint not null default 0,
                    constraint uk_tenant_usage_day unique (tenant_id, usage_date)
                )""");
            statement.execute("""
                create table error_events (
                    id bigserial primary key,
                    tenant_id bigint references tenants(id),
                    fingerprint varchar(64) not null,
                    exception varchar(200) not null,
                    message varchar(1000),
                    location varchar(300),
                    method varchar(10),
                    path varchar(300),
                    request_id varchar(40),
                    occurrences integer not null default 1,
                    first_seen timestamp(6) not null,
                    last_seen timestamp(6) not null,
                    resolved boolean not null default false
                )""");
            statement.execute("create index ix_error_events_fingerprint on error_events (fingerprint, tenant_id)");
            if (RowLevelSecurity.isPostgres(context.getConnection())) {
                RowLevelSecurity.byTenantColumn(statement, "tenant_usage_daily");
                RowLevelSecurity.byTenantColumn(statement, "error_events");
            }
        }
    }
}
