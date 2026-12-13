-- A company's lifecycle and plan, managed by platform admins (Phase 2).
alter table tenants add column status varchar(20) default 'ACTIVE' not null;
alter table tenants add constraint ck_tenants_status check (status in ('ACTIVE', 'SUSPENDED', 'DELETED'));
alter table tenants add column plan varchar(20) default 'TRIAL' not null;
alter table tenants add column trial_ends_at timestamp(6);
alter table tenants add column created_at timestamp(6);
alter table tenants add column suspended_at timestamp(6);
alter table tenants add column suspended_reason varchar(500);
alter table tenants add column deleted_at timestamp(6);
update tenants set created_at = current_timestamp where created_at is null;

-- Last successful login, for usage figures.
alter table users add column last_login_at timestamp(6);
