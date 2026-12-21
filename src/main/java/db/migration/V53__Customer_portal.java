package db.migration;

import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * Asiakasportaali and the website request form: the company's form (a public key, on or off, intro,
 * services, thank-you text) and customers' sign-in links (only a hash of the token is kept).
 */
public class V53__Customer_portal extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        try (Statement statement = context.getConnection().createStatement()) {
            statement.execute("""
                create table request_forms (
                    id bigserial primary key,
                    tenant_id bigint not null unique references tenants(id),
                    form_key varchar(40) not null unique,
                    enabled boolean not null default false,
                    intro varchar(1000),
                    services varchar(2000),
                    thanks varchar(1000),
                    updated_at timestamp not null
                )""");
            statement.execute("""
                create table customer_portal_links (
                    id bigserial primary key,
                    tenant_id bigint not null references tenants(id),
                    customer_id bigint not null references customers(id) on delete cascade,
                    token_hash varchar(64) not null unique,
                    created_at timestamp not null,
                    expires_at timestamp not null,
                    last_used_at timestamp
                )""");
            if (RowLevelSecurity.isPostgres(context.getConnection())) {
                RowLevelSecurity.byTenantColumn(statement, "request_forms");
                RowLevelSecurity.byTenantColumn(statement, "customer_portal_links");
            }
        }
    }
}
