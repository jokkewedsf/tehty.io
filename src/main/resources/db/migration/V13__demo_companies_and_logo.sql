-- A company's logo (data URL), shown in the app.
alter table tenants add column logo_data_url text;

-- Demo companies for sales (Phase 3). A demo never mixes with real data: it is its own company,
-- marked demo, and is purged when it expires.
alter table tenants add column demo boolean default false not null;
alter table tenants add column demo_industry varchar(20);
alter table tenants add column demo_expires_at timestamp(6);
-- Hash of the token in the demo's share link (the link itself is never stored).
alter table tenants add column demo_share_token_hash varchar(64);
-- The tenant-seed.v1 the demo was made from, so a reset rebuilds the same demo with current dates.
alter table tenants add column demo_seed text;
create unique index ux_tenants_demo_share_token on tenants (demo_share_token_hash);
