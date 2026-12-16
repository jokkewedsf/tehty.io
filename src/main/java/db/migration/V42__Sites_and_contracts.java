package db.migration;

import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * Kohderekisteri and huoltosopimukset: a customer's sites (properties, flats, machine rooms) and
 * recurring service contracts that create the next visit and the recurring fee by themselves.
 */
public class V42__Sites_and_contracts extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        try (Statement statement = context.getConnection().createStatement()) {
            statement.execute("""
                create table sites (
                    id bigserial primary key,
                    tenant_id bigint not null references tenants(id),
                    customer_id bigint not null references customers(id) on delete cascade,
                    name varchar(120) not null,
                    address varchar(200),
                    postal_code varchar(10),
                    city varchar(80),
                    access_info varchar(500),
                    notes varchar(2000),
                    created_at timestamp(6) not null
                )""");
            statement.execute("create index ix_sites_customer on sites (customer_id)");
            statement.execute("""
                create table service_contracts (
                    id bigserial primary key,
                    tenant_id bigint not null references tenants(id),
                    customer_id bigint not null references customers(id) on delete cascade,
                    site_id bigint references sites(id) on delete set null,
                    name varchar(120) not null,
                    description varchar(2000),
                    visit_interval_months int,
                    next_visit_date date,
                    visit_budget numeric(12,2),
                    fee_amount numeric(12,2),
                    fee_interval_months int,
                    next_fee_date date,
                    fee_text varchar(200),
                    lead_days int not null default 14,
                    active boolean not null default true,
                    last_visit_project_id bigint,
                    last_fee_invoice_id bigint,
                    created_at timestamp(6) not null
                )""");
            statement.execute("create index ix_contracts_tenant on service_contracts (tenant_id)");
            statement.execute("alter table projects add column site_id bigint references sites(id) on delete set null");
            statement.execute("alter table projects add column contract_id bigint references service_contracts(id) on delete set null");
            if (RowLevelSecurity.isPostgres(context.getConnection())) {
                RowLevelSecurity.byTenantColumn(statement, "sites");
                RowLevelSecurity.byTenantColumn(statement, "service_contracts");
            }
        }
    }
}
