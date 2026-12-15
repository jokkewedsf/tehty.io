package db.migration;

import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** Text messages to customers, sent in the background with retries like emails. */
public class V37__Sms_outbox extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        try (Statement statement = context.getConnection().createStatement()) {
            statement.execute("""
                create table sms_outbox (
                    id bigserial primary key,
                    tenant_id bigint not null references tenants(id),
                    project_id bigint references projects(id) on delete set null,
                    dedupe_key varchar(120),
                    to_number varchar(20) not null,
                    sender varchar(11) not null,
                    body varchar(640) not null,
                    purpose varchar(30) not null,
                    status varchar(10) not null,
                    attempts integer not null default 0,
                    next_attempt_at timestamp(6) not null,
                    last_error varchar(500),
                    provider_id varchar(100),
                    created_at timestamp(6) not null,
                    sent_at timestamp(6),
                    constraint uk_sms_dedupe unique (dedupe_key)
                )""");
            statement.execute("create index ix_sms_due on sms_outbox (status, next_attempt_at)");
            if (RowLevelSecurity.isPostgres(context.getConnection())) {
                RowLevelSecurity.byTenantColumn(statement, "sms_outbox");
            }
        }
    }
}
