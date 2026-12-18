package db.migration;

import java.sql.Statement;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * The job card as in Jobi's project form: contract value, the customer's or own project number,
 * delivery date, the buyer's reference for invoices, the reference suppliers put on purchase invoices,
 * work types the job allows, tracking codes (dimensions), foreman, on-site phone and e-mail, and the
 * job's own purchase margin with how it is counted.
 */
public class V50__Project_details extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        try (Statement statement = context.getConnection().createStatement()) {
            for (String column : new String[] {
                "contract_value numeric(14,2)", "project_number varchar(60)", "delivery_date date", "buyer_reference varchar(70)",
                "purchase_reference varchar(70)", "allowed_work_types varchar(500)", "tracking_codes varchar(2000)", "foreman_id bigint",
                "contact_phone varchar(40)", "contact_email varchar(200)", "purchase_margin_percent numeric(6,2)", "margin_method varchar(10)"}) {
                statement.execute("alter table projects add column " + column);
            }
            statement.execute("create index idx_projects_purchase_reference on projects (tenant_id, purchase_reference)");
        }
    }
}
