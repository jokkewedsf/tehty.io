-- The company's own contact and bank details, and a snapshot of them on each invoice.

alter table tenants add column street_address varchar(200);
alter table tenants add column postal_code varchar(10);
alter table tenants add column city varchar(100);
alter table tenants add column email varchar(200);
alter table tenants add column phone varchar(50);
alter table tenants add column iban varchar(34);
alter table tenants add column bic varchar(11);
alter table tenants add column payment_term_days integer default 14 not null;

alter table invoices add column seller_address varchar(400);
alter table invoices add column seller_email varchar(200);
alter table invoices add column seller_phone varchar(50);
alter table invoices add column seller_iban varchar(34);
alter table invoices add column seller_bic varchar(11);
