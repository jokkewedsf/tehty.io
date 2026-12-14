package db.migration;

import java.sql.Connection;
import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * The invoice editor: draft invoices with edited lines (product code, discount %, comment rows,
 * manual labour and material rows), reverse-charge VAT for construction services, the buyer's
 * reference, late-payment interest and extra text.
 */
public class V31__Invoice_editor extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        try (Statement statement = connection.createStatement()) {
            statement.execute("alter table invoice_lines add column product_code varchar(40)");
            statement.execute("alter table invoice_lines add column discount_percent numeric(5, 2)");
            statement.execute("alter table invoice_lines add column manual boolean default false not null");
            if (RowLevelSecurity.isPostgres(connection)) {
                statement.execute("alter table invoice_lines drop constraint if exists invoice_lines_kind_check");
                statement.execute("alter table invoice_lines add constraint invoice_lines_kind_check check (kind in "
                    + "('LABOUR','MATERIAL','PURCHASE','INSTALMENT','EXTRA_WORK','COMMENT'))");
            }
            statement.execute("alter table invoices add column vat_mode varchar(20)");
            statement.execute("alter table invoices add column buyer_reference varchar(70)");
            statement.execute("alter table invoices add column late_interest numeric(5, 2)");
            statement.execute("alter table invoices add column extra_text varchar(1000)");
        }
    }
}
