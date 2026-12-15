package db.migration;

import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** Phones registered for push notifications (the native apps). */
public class V39__Device_tokens extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        try (Statement statement = context.getConnection().createStatement()) {
            statement.execute("""
                create table device_tokens (
                    id bigserial primary key,
                    tenant_id bigint not null references tenants(id),
                    user_id bigint not null references users(id) on delete cascade,
                    platform varchar(10) not null,
                    token varchar(400) not null,
                    created_at timestamp(6) not null,
                    last_seen_at timestamp(6) not null,
                    constraint uk_device_token unique (token)
                )""");
            statement.execute("create index ix_device_tokens_user on device_tokens (user_id)");
            if (RowLevelSecurity.isPostgres(context.getConnection())) {
                RowLevelSecurity.byTenantColumn(statement, "device_tokens");
            }
        }
    }
}
