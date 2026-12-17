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
| 4 | PWA and UX | Installable PWA (manifest, service worker, install card) with an offline queue for the technician's work card (Idempotency-Key makes resends safe); six-group navigation; Finnish (default), Swedish and English for the app frame, login and technician screens; onboarding checklist; feature switches with platform and per-company values ("mobile apps coming soon"); axe WCAG 2.1 AA audit clean on every page in light and dark mode | Done |
| 5 | Work board and calendars | Trello-style board: columns per stage, drag-and-drop cards for jobs, quotes and tasks, labels, assignees, due dates, checklists on cards, filters per technician and work type. Two-way calendar sync with Google Calendar and Microsoft Outlook (OAuth; scheduled visits go out, busy times come in), plus a read-only iCal feed for any other calendar | Done: boards with templates, drag and drop, labels, assignees, due dates and checklists (V16); calendar feed link, Google and Microsoft OAuth sync with busy times on the schedule (V17) |
| 6 | Job hub | Job page as tiles with live counts; contacts, sub-jobs, files (in PostgreSQL, 15 MB each, 5 GB per company), site diary with a suggestion from the day's hours, sign-offs, complaints with a customer link, billing status and "mark billed", profitability with manual costs (V18) | Done |
| 7 | Forms and quote pipeline | Form templates per trade (roof inspection, moisture measurement, pressure test, electrical commissioning) producing PDF reports; quote pipeline (requests, sent, won, lost, archive) with values, owner and follow-ups; purchase orders to suppliers | Done: six built-in forms and company templates with PDF reports (V19); quote pipeline with requests, owner, follow-up, lost reasons and CSV (V20); purchase orders sent by email, received onto jobs, matched to invoices (V21) |
| 8 | AI | Job reports from notes and photos, checklist suggestions, job history summaries, invoice drafts with anomaly checks, quote text, demo generation from company info; site diary from voice, forms from photos, complaint triage, profitability warnings | Done: provider layer with Claude through the official Java SDK, structured outputs and refusal fallback; run log with tokens, cost and decisions; monthly limits per company; per-feature model, effort and prompt in Ylläpito; ten features as drafts a person reviews (V22) |
| 9 | Import wizard | Upload, column detection, AI-assisted mapping, preview with errors and duplicates, dry run, rollback, saved mappings, Finnish formats, SKU-matched price list updates | Done: customers and price lists from CSV or Excel (Asetukset > Tuonti); preview is the dry run; whole imports roll back; AI column matching sees only the shape of values (V23) |
| 10 | Plans and billing | The plans in docs/PRICING.md: trial, Perus, Pro, Yritys; features and user limits by plan; AI credits per feature instead of euros, packs and capped automatic top-up; upgrade prompts; Stripe; revenue, AI cost and margin per company in Ylläpito | Done: plans in `billing/Plan.java` with changes to locked features refused (402) but data readable; AI credits with packs and capped top-up; Asetukset > Paketti; Ylläpito > Laskutus with margin and CSV; card payments still to connect (V24) |
| 11 | Map (Kartta) | Jobs, sites and customers on a map coloured by status; filters by day, technician, work type and status; a technician's day as a route with drive times; nearest free technician for a new job; open the job or navigate from a pin; select sites by drawing an area (maintenance rounds, sales); optional technician locations during working hours only, with consent. Needs a map tile, address lookup and routing provider (for example the National Land Survey of Finland's open maps and address search, plus a routing service) | Done: Työt > Kartta with status pins, filters, a technician's day as a route with estimated drive times and a shorter order, nearest technicians, area selection with CSV, moving a pin by hand; addresses looked up in the background (newest first, one a second); a Pro feature; live technician positions left out until consent and privacy are decided (V25) |
| 12 | Integrations and public API | Adapter interface, encrypted credentials, sync status, retries, error log, webhooks, API keys; accounting adapters once partner access exists; Urakkamaailma.fi import by forwarded email or pasted text | In progress: Asetukset > Integraatiot for Procountor, Netvisor, Fennoa, Easor, Visma Fivaldi and Maventa: sales invoices out as Finvoice 3.0 (each once per system), supplier Finvoice e-invoices in with purchase order matching, transfer log, API credentials stored encrypted (Yritys), customers' e-invoice address (V26). Added Visma Nova, Talenom, Heeros Venda, Ropo Capital, payroll material for Mepco, Tikon, Procountor and Talenom from approved hours, and customer satisfaction surveys (V27). Public API (V28): API keys (Yritys, owner only, shown once, stored hashed; read = read-only user, write = office user), signed webhooks (invoice.created, invoice.paid, job.completed, quote.accepted, survey.answered) with retries and a guard against internal addresses, and customer messages from the job page. Live vendor API calls wait for each vendor's documentation and test credentials. Urakkamaailma: covered by pasting the job text into the AI quote draft until they offer an API |
| 13 | Observability and GDPR | GDPR export and deletion per company and personal export; grouped server errors, per-company usage and JSON logs (done) | |
| 14 | Native apps | Capacitor apps for iOS and Android, push notifications, tenant lookup by email or QR code | |

## Jobi parity (Phase 13)

Compared against Jobi's screens (customer card, quotes, jobs, report builder, orders, calendar, task lists, hours, materials, invoices, employees, pay, admin settings). In order:

- **A, working time (V29):** absences and expense claims with approval, monthly hour balance, pay details (payroll number, hourly wage, hourly cost with overheads, daily hours, wage group) and company expense rates. Hourly cost is the labour cost in profitability; absences and claims go into the payroll file.
- **B, customer card:** company details by Y-tunnus, billing and delivery addresses, invoicing defaults per customer (payment term, delivery method, language, purchase margin %).
- **C, jobs and invoicing:** job list tabs with counts, job report builder, discount % and comment rows on quotes and invoices, combined invoice, approval of materials added in the field.
- **D, settings:** second bank account, auxiliary trade names, business divisions, API key expiry, invoice defaults and reminder text, calendar categories, time-entry rules, configurable job statuses. The four fixed roles stay; a custom role editor only if asked.
- **E, operating logic:**
  - Settings are one list of topics, as in Jobi's admin menu.
  - On the job page, each person chooses the tiles and the Tiedot cards (V40, `user_preferences`).
  - The job page shows:
    - Asiakastiedot (Y-tunnus, phone, email);
    - "Muokattu … – nimi" (V41, `projects.updated_by_name`);
    - "Näytä tarjous" for jobs made from a quote;
    - the forms summary (done / total, last filled, by whom);
    - a profitability PDF.
  - The schedule is coloured by job category.
  - The hours form takes the company's default times.
  - Käyttöoikeudet for field workers, all enforced by the server: may create jobs, see all jobs or only their own, add new materials.
  - Palkanmaksukausi (month, two weeks or week) sets the payroll export's default period. The liukuman seurantajakso (week, month, quarter or year) sets the period of the hour balance.

## Compared with Finago Ecom (rakennusalan ohjelmisto)

Ecom is Kenttä's closest rival among the established products: invoicing, projects and stock in one product, owned by Finago, the company behind Procountor. Read from ecom.fi on 16.12.2026.

**Ecom has these and Kenttä already matches them:**
- sales and purchase invoices, with payments followed;
- work orders, and projects with fixed instalments plus separately billed work;
- Talo 80 budgets;
- built-in inspection forms, site files and photos;
- calendar; timer to hours; payroll transfer;
- accounting transfer (Procountor, Netvisor);
- the Tax Administration's construction reporting; quotes; roles.

**Missing from Kenttä, in order of value:**

1. **Done (V42): recurring jobs and contract billing (toistuvat työt):**
   - seasonal servicing and service contracts that create the next visit by themselves;
   - recurring invoices such as annual fees and rents.

   This is central for HVAC and property maintenance.
2. **Done (V42): site register (kohderekisteri):**
   - a customer's sites (properties, flats, machine rooms) kept apart from the jobs on them;
   - each site's history.
3. **Done (V43): paying purchase invoices:** after approval, a SEPA payment file (pain.001) for the bank. Today Kenttä only books purchase invoices to jobs.
4. **Done: bookkeeper access (kirjanpitäjä):** a user who sees invoices, purchases and exports but no prices on site. Free to invite.
5. **Done (V45): resources (kalusto):** equipment and vehicles booked on a job's work phases next to people, and shown in the schedule.
6. **Done (V46): stock (varasto):**
   - warehouse locations, stock counts and reservations;
   - purchase invoice rows to stock.
7. **Done (V47): pricing rules (hinnoittelusäännöt):** customer and product-group discounts and price lists, and default prices applied automatically.
8. **Wholesaler price lists** (Ahlsell, Rexel, Onninen, Dahl, Sonepar): ready-made product registers. These need agreements with the wholesalers; until then the CSV import brings them in.
9. **Calendar timeline view** next to week, day and board.
10. **Invoice financing and collection with partners** (Ropo-type): selling or moving an overdue invoice to collection from the invoice.

**Principles worth copying:**
- **Start free, pay as you grow:** a free tier (10 invoices a year), then pay per document or per user. Kenttä's 30-day trial could become a permanent small free tier.
- **The first screen shows all running work.** The menu is short: sales invoices, purchase invoices, projects, inspection forms, customers, settings.
- **Help for the bookkeeper**, so accounting firms recommend the product.
- **Guides and recorded webinars** (project management, profitability, hours) as marketing, plus a page in Swedish.

## AI (Phase 8)

- **Drafts only.** Every feature returns a draft that the app shows with a "Tekoälyn luonnos" label. Nothing is saved until the person opens the normal form from the draft and saves it; using or discarding the draft is logged.
- **Provider layer.** `ai/AiProvider` is the interface; `ClaudeProvider` uses the official Anthropic Java SDK with structured outputs (the draft's JSON schema in `resources/ai/schemas`) and the server-side refusal fallback. Another vendor is a new implementation selected with `AI_PROVIDER`. `AiService` checks every draft against its schema again before showing it.
- **Model and prompts.** Default model `claude-opus-5-5` (`AI_MODEL`); each feature has a default effort. Prompts are in `resources/ai/prompts` (Finnish); the platform admin can override model, effort and prompt per feature, or switch a feature off, in Ylläpito > Tekoäly. The JSON shape is fixed because the app reads it.
- **Tenant isolation.** A feature's data is loaded through the requesting user's own company and access checks; customers' e-mail addresses and phone numbers are not sent. Text from customers and suppliers is wrapped as data, and the prompt tells the model not to follow instructions in it. API data is not used for model training under Anthropic's commercial terms.
- **Log, cost and limits.** `ai_runs` (row-level security) stores every call: feature, user, model, tokens, cost, duration, the draft and the decision. Cost is priced from the model's list price; each company has a monthly limit in euros (default 20 €, demos 3 €, per company in Ylläpito). Calls never hold a database transaction open.
- **Dictation** uses the browser's speech recognition (Finnish); audio does not go through Kenttä. Photos are shrunk to at most 1600 px JPEG on the device before sending.

## Assumptions

- The `tehty.io` domain is ours and its DNS can be changed.
- Netvisor, Procountor and Visma adapters need partner or developer agreements before they can be built against their sandboxes.
- Urakkamaailma.fi publishes no API that we know of; a direct integration needs their cooperation. Until then the import works from the job email or page the company receives.
- Google and Microsoft calendar sync need OAuth apps registered in Google Cloud and Microsoft Entra under the service's own accounts.
- Sending real email needs an EU email provider account; until then emails go to an outbox table and the log.

### Työehtosopimus (TES): supplements and annual holidays

- **Settings:** Asetukset > Työehtosopimus stores `CompanySettings.Agreement`. The fields are the template name (NONE, LAW, CONSTRUCTION, BUILDING_SERVICES, ELECTRICAL, PROPERTY_SERVICES, TECHNOLOGY or CUSTOM) and the rules: daily and weekly hours, overtime percentages, evening and night windows with euros per hour, Saturday euros, the Sunday percentage, holiday days per month and holiday bonus, plus a payroll code for each supplement.
- **Templates:** the templates live in the frontend (`lib/tes.ts`) and only fill in values. The server keeps the numbers, so the company can change any of them. Euro amounts start at 0, because they change every year in each agreement's pay tables.
- **Arithmetic:** `tes/TesRules` (Java) and `lib/tes.ts` (demo) use the same rules.
  - Daily overtime: first N hours, then the rest.
  - Weekly overtime: normal hours over the weekly limit.
  - Evening and night hours come from each entry's start and end time.
  - Saturday is marked separately; Sundays, church holidays, May Day and Independence Day count as Sunday work.
  - Holiday accrual follows the Annual Holidays Act: a full month is 14 days or 35 hours; the longer rate applies once employment has lasted a year by 31 March; fractions of a day round up.
- **Data used:** only approved hours count. Holiday, sick leave, a child's sickness and time off count as days at work for accrual. Days taken are approved holiday absences, counted on Monday–Saturday.
- **Where it shows:**
  - Palkat shows supplements for the pay period and each person's holidays: earned by 31 March, taken, left, and accruing now. The employment start date is entered in Palkat.
  - The payroll CSV gets one row per person, day and supplement, with hours and, for euro supplements, euros.
