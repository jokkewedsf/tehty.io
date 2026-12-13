# Architecture and roadmap

Kenttä is becoming a multi-tenant SaaS for Finnish trade companies (HVAC/plumbing, electrical, construction, property maintenance). This document records the architecture decisions and the phased roadmap. Each phase lands as one pull request of small commits.

## Decisions

| Topic | Decision | Why | Tradeoff |
| --- | --- | --- | --- |
| Stack | Keep Spring Boot (Java 17) for the backend; TypeScript (Next.js) for the web app and the future mobile apps | The backend holds tested Finnish business rules (invoicing, reference numbers, household credit, Talo80); a rewrite is the riskiest, least valuable option | Two languages. The typed TypeScript client is generated from the OpenAPI description when the mobile work starts |
| Tenancy | One shared schema, `tenant_id` on every table, plus PostgreSQL row-level security (Phase 1) | `tenant_id` is already everywhere; many small tenants and short-lived demo tenants make schema-per-tenant costly (N migrations, pooling per schema); RLS makes the database refuse other companies' rows even if code forgets a filter | RLS tests need PostgreSQL, so CI runs the suite on PostgreSQL |
| Tenant routing | Wildcard DNS `*.tehty.io`; the tenant is resolved from the Host header (subdomain or custom domain) and must match the login | One deployment serves every company; the website and API share each company's origin | Wildcard certificates on Render need verifying; fallback is Cloudflare in front. Customers' own domains via Cloudflare for SaaS |
| API | REST, versioned `/api/v1`, OpenAPI at `/api/v1/openapi.json`, bearer tokens | Mobile apps need no backend rewrite | `/api` stays as an alias until old clients are gone |
| Platform admins | Users whose email is in PLATFORM_ADMIN_EMAILS; separate from company roles. Support logins are short tokens that never carry platform rights | No new account type or login flow to build or secure | Adding an admin is a configuration change and restart. Multi-factor login for admins is still to do |
| Roles | Owner > office > technician, plus read-only | Matches small trade companies; one rule blocks every write by read-only users | |
| Mobile | Phase 1 PWA (offline queue for time entries, materials, checklists); Phase 2 Capacitor apps with push | The UI is already phone-first, so one codebase | Capacitor apps feel slightly less native than React Native |
| AI | `AiProvider` interface, Claude by default (official `anthropic-java` SDK, model `claude-opus-5-5`, configurable per feature and tenant); structured JSON output; drafts only; every call logged with tokens and cost; per-tenant limits | Provider-agnostic, auditable, human in the loop | Inference may run outside the EU: list Anthropic as a subprocessor |
| Seed data | One versioned JSON schema (`tenant-seed.v1`) for industry demo templates, AI-generated demos and data import | One validator and one transactional importer | |
| Hosting | Render, Frankfurt (EU data residency); PostgreSQL point-in-time backups | Already set up | |

## Roadmap (riskiest first)

| # | Phase | Contents | Status |
| --- | --- | --- | --- |
| 0 | Foundations | CI with PostgreSQL, `/api/v1` and OpenAPI, four roles, audit log, encrypted secrets, docs | Done |
| 1 | Tenancy and domains | Row-level security on all tables, Host-header tenant routing, slug rules and reserved names, idempotent logged provisioning (tenant, owner, defaults, subdomain, welcome email via outbox), slug change, custom domains, isolation tests | Done |
| 2 | Super-admin | All tenants with status, plan and usage; create customers through provisioning; suspend and delete; impersonation with audit; rate limiting | Done |
| 3 | Demo system | Demo tenants (label, one-click reset, expiry, share link), four Finnish industry templates, demo from company info, guided 10-minute tour (see docs/DEMO.md). The in-browser demo on GitHub Pages stays until the server is hosted | Done |
| 4 | PWA and UX | Installable PWA with offline queue, at most six navigation items, Finnish/English/Swedish, onboarding checklist, WCAG AA, "mobile apps coming soon" flag | Next |
| 5 | AI | Job reports from notes and photos, checklist suggestions, job history summaries, invoice drafts with anomaly checks, quote text, demo generation from company info | |
| 6 | Import wizard | Upload, column detection, AI-assisted mapping, preview with errors and duplicates, dry run, rollback, saved mappings, Finnish formats, SKU-matched price list updates | |
| 7 | Integrations and public API | Adapter interface, encrypted credentials, sync status, retries, error log, webhooks, API keys; accounting adapters once partner access exists | |
| 8 | Plans and observability | Trial, plans and limits (Stripe-ready), error tracking, per-tenant usage metrics, GDPR export and deletion | |
| 9 | Native apps | Capacitor apps for iOS and Android, push notifications, tenant lookup by email or QR code | |

## Assumptions

- The `tehty.io` domain is ours and its DNS can be changed.
- Netvisor, Procountor and Visma adapters need partner or developer agreements before they can be built against their sandboxes.
- Sending real email needs an EU email provider account; until then emails go to an outbox table and the log.
