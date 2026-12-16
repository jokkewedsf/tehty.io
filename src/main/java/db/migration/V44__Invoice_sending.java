package db.migration;

import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** When and how an invoice was sent to the customer: EMAIL, EINVOICE or PAPER. */
public class V44__Invoice_sending extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        try (Statement statement = context.getConnection().createStatement()) {
            statement.execute("alter table invoices add column sent_at timestamp(6)");
            statement.execute("alter table invoices add column sent_via varchar(10)");
        }
    }
}
