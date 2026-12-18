package db.migration;

import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;


/**
 * The customer card as in Jobi: address refinements (c/o, second line), the delivery country, an
 * invoicing e-mail, the e-invoice operator's name, accounting and organisation ids, the default VAT
 * treatment, unit prices with or without VAT, how price changes show on invoice rows, delivery method
 * and terms, how the purchase margin is counted; and the customer's own contact people.
 */
public class V49__Customer_billing_profile extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        try (Statement statement = context.getConnection().createStatement()) {
            for (String column : new String[] {
                "billing_attention varchar(120)", "billing_address2 varchar(200)", "delivery_attention varchar(120)", "delivery_address2 varchar(200)",
                "delivery_country varchar(2)", "invoice_email varchar(200)", "einvoice_operator_name varchar(100)", "accounting_id varchar(60)",
                "organisation_id varchar(60)", "vat_mode varchar(20)", "unit_prices_with_vat boolean", "price_adjustment varchar(20)",
                "delivery_method varchar(60)", "delivery_terms varchar(60)", "margin_method varchar(10)"}) {
                statement.execute("alter table customers add column " + column);
            }
            statement.execute("""
                create table customer_contacts (
                    id bigserial primary key,
                    tenant_id bigint not null references tenants(id),
                    customer_id bigint not null references customers(id) on delete cascade,
                    name varchar(120) not null,
                    role varchar(80),
                    phone varchar(40),
                    email varchar(200),
                    created_at timestamp not null
                )""");
            statement.execute("create index idx_customer_contacts_customer on customer_contacts (customer_id)");
            if (RowLevelSecurity.isPostgres(context.getConnection())) {
                RowLevelSecurity.byTenantColumn(statement, "customer_contacts");
            }
        }
    }
}
