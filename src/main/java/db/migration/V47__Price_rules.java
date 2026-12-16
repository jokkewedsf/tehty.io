package db.migration;

import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * Hinnoittelusäännöt: a customer's discounts and agreed prices on materials, for all materials, a
 * product group (category) or one material. The most specific rule wins.
 */
public class V47__Price_rules extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        try (Statement statement = context.getConnection().createStatement()) {
            statement.execute("""
                create table price_rules (
                    id bigserial primary key,
                    tenant_id bigint not null references tenants(id),
                    customer_id bigint not null references customers(id) on delete cascade,
                    category varchar(120),
                    material_id bigint references materials(id) on delete cascade,
                    discount_percent numeric(5,2),
                    fixed_price numeric(12,2),
                    note varchar(200),
                    created_at timestamp(6) not null
                )""");
            statement.execute("create index ix_price_rules_customer on price_rules (customer_id)");
            if (RowLevelSecurity.isPostgres(context.getConnection())) {
                RowLevelSecurity.byTenantColumn(statement, "price_rules");
            }
        }
    }
}
