package db.migration;

import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** Paying purchase invoices: the supplier's account and reference, approval, and when the payment went to the bank. */
public class V43__Purchase_payments extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        try (Statement statement = context.getConnection().createStatement()) {
            statement.execute("alter table purchase_invoices add column supplier_iban varchar(34)");
            statement.execute("alter table purchase_invoices add column supplier_bic varchar(11)");
            statement.execute("alter table purchase_invoices add column payment_reference varchar(35)");
            statement.execute("alter table purchase_invoices add column payment_status varchar(12) default 'OPEN' not null");
            statement.execute("alter table purchase_invoices add column approved_by_name varchar(120)");
            statement.execute("alter table purchase_invoices add column approved_at timestamp(6)");
            statement.execute("alter table purchase_invoices add column paid_on date");
        }
    }
}
