package db.migration;

import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * Lisävalinnat on quotes (extras the customer may tick, each with its own price) and quote follow-ups
 * (when the quote was sent, how many reminders went out and when the last one did).
 */
public class V54__Quote_options_and_follow_ups extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        try (Statement statement = context.getConnection().createStatement()) {
            statement.execute("""
                create table quote_options (
                    id bigserial primary key,
                    tenant_id bigint not null references tenants(id),
                    quote_id bigint not null references quotes(id) on delete cascade,
                    title varchar(160) not null,
                    description varchar(1000),
                    amount numeric(12,2) not null,
                    selected boolean not null default false,
                    position integer not null default 0
                )""");
            statement.execute("create index idx_quote_options_quote on quote_options (quote_id)");
            statement.execute("alter table quotes add column sent_at timestamp");
            statement.execute("alter table quotes add column follow_ups_sent integer not null default 0");
            statement.execute("alter table quotes add column last_follow_up_at timestamp");
            if (RowLevelSecurity.isPostgres(context.getConnection())) {
                RowLevelSecurity.byTenantColumn(statement, "quote_options");
            }
        }
    }
}
