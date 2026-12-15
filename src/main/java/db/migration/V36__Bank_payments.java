package db.migration;

import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** Payments read from bank statement files and matched to invoices by reference number. */
public class V36__Bank_payments extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        try (Statement statement = context.getConnection().createStatement()) {
            statement.execute("alter table invoices add column paid_amount numeric(12,2)");
            statement.execute("alter table invoices add column paid_on date");
            statement.execute("""
                create table bank_payments (
                    id bigserial primary key,
                    tenant_id bigint not null references tenants(id),
                    archive_id varchar(60) not null,
                    booking_date date not null,
                    amount numeric(12,2) not null,
                    reference varchar(40),
                    payer_name varchar(140),
                    source_file varchar(200),
                    invoice_id bigint references invoices(id) on delete set null,
                    outcome varchar(20) not null,
                    created_at timestamp(6) not null,
                    created_by varchar(200),
                    constraint uk_bank_payment_archive unique (tenant_id, archive_id)
                )""");
            if (RowLevelSecurity.isPostgres(context.getConnection())) {
                RowLevelSecurity.byTenantColumn(statement, "bank_payments");
            }
        }
    }
}
