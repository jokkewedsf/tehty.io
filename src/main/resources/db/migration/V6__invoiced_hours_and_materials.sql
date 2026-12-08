-- Hours and materials remember the invoice that billed them, so a job cannot bill the same work twice.
-- Rows logged before this migration stay unlinked; invoices created before it billed whole jobs.

alter table timesheet_entries add column invoice_id bigint;
alter table timesheet_entries
    add constraint fk_timesheet_invoice foreign key (invoice_id) references invoices;

alter table job_materials add column invoice_id bigint;
alter table job_materials
    add constraint fk_job_material_invoice foreign key (invoice_id) references invoices;
