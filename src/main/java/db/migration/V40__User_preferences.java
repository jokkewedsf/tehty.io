package db.migration;

import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** A person's own view choices (which parts of a job page they see), the same on phone and desktop. */
public class V40__User_preferences extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        try (Statement statement = context.getConnection().createStatement()) {
            statement.execute("""
                create table user_preferences (
                    id bigserial primary key,
                    tenant_id bigint not null references tenants(id),
                    user_id bigint not null references users(id) on delete cascade,
                    pref_key varchar(40) not null,
                    pref_value text not null,
                    updated_at timestamp(6) not null,
                    constraint uk_user_preference unique (user_id, pref_key)
                )""");
            if (RowLevelSecurity.isPostgres(context.getConnection())) {
                RowLevelSecurity.byTenantColumn(statement, "user_preferences");
            }
        }
    }
}
