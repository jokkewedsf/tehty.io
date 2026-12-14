package db.migration;

import java.sql.Connection;
import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * The customer card: postal code for the billing address, a separate delivery address, country,
 * and invoicing defaults (how the invoice is sent, payment term, language, purchase-invoice margin).
 */
public class V30__Customer_card extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        try (Statement statement = connection.createStatement()) {
            for (String column : new String[] {
                "postal_code varchar(10)",
                "delivery_address varchar(500)",
                "delivery_postal_code varchar(10)",
                "delivery_city varchar(100)",
                "country varchar(2)",
                "invoice_delivery varchar(10)",
                "payment_term_days integer",
                "invoice_language varchar(2)",
                "purchase_margin_percent numeric(6, 2)",
                "notes varchar(2000)"}) {
                statement.execute("alter table customers add column " + column);
            }
        }
    }
}
