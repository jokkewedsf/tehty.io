# Kenttä

Kenttä is an operations system (toiminnanohjausjärjestelmä) for Finnish construction, plumbing/HVAC and electrical contractors: quotes, jobs, scheduling, hours, materials, project cost tracking by Talo80 code, purchase invoices and Finnish invoicing.

- **Backend:** Java 17, Spring Boot 3, PostgreSQL with Flyway migrations (`src/`)
- **Frontend:** Next.js static export (`frontend/`), bundled into the backend for production
- **Hosting:** Render, Frankfurt (`render.yaml`); a browser-only demo on GitHub Pages

See [DEPLOYMENT.md](DEPLOYMENT.md) for running and deploying it, [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the architecture and the roadmap to a multi-tenant SaaS, and [docs/DEMO.md](docs/DEMO.md) for sales demos and the 10-minute demo script.

## Features

| Area | What it does |
| --- | --- |
| Companies and users | Self-serve sign-up with business ID check; owners invite users with one-time links; four roles (below); login tokens; audit log |
| Company settings | Address, contact details, IBAN/BIC, payment term; work types with hourly and cost rates |
| Customers and quotes | Quotes priced from work type rates and the company's materials; customer portal where the customer accepts or rejects; quote to job |
| Jobs | Job sheet, dispatch calendar, My Day on the phone with timer, photos, checklist and customer signature |
| Hours | Logged on the job or by timer; weekly hours view with admin approval |
| Cost tracking | Budget lines per job by Talo80 code; hours, materials and purchase invoices booked to them; budget vs actual |
| Purchase invoices | Supplier invoices (incl. construction reverse charge) split over jobs and budget lines; duplicate check |
| Invoicing | Invoice from a job's unbilled hours and materials; Finnish reference number and bank barcode; PDF; household tax credit estimate |
| Reports | Open, overdue and paid invoices; every job's costs, invoicing and margin |
| Job hub | Each job opens as a page of tiles with live counts: info and contacts (tap to call, map), hours and materials, tasks, files in folders, site diary, sign-offs, complaints (also from a customer link with photos), sub-jobs, billing status ("mark billed" for work billed elsewhere), profitability with hand-entered costs, budget |
| Forms | Pressure test, moisture measurement, commissioning record, roof report, service visit and handover forms, plus the company's own (Asetukset > Lomakepohjat); filled on site field by field with photos and signatures; PDF report |
| Quote pipeline | Requests, sent, won, lost and archive with counts, value and win rate; owner and follow-up date per quote; lost reasons; filters; CSV for Excel |
| Purchase orders | Orders to suppliers from a job (catalogue or free text), sent by email with a PDF, confirmed, received onto the job at the ordered price, matched to the supplier's invoice |
| Work boards | Trello-style boards (Työt > Taulut) from templates (jobs, maintenance, sales or empty): drag cards between columns, labels, due dates, assignee, checklist, link to a job; filter by person or label |
| Calendars | Personal calendar link for any calendar app; two-way sync with Google Calendar and Outlook: visits go to the user's calendar, busy times show on the schedule (Asetukset > Kalenteri) |
| Phone app | Installable from the browser (home screen); the technician's work card works without a connection and sends its entries when the connection returns, each exactly once |
| Languages | Finnish (default), Swedish and English for the menu, login and the technician's screens; the rest of the app is still Finnish |
| First steps | Checklist on the home page for a new company's owner and office, ticked from the company's own data |
| AI assistant | Drafts that a person checks before saving: site diary from typed or dictated notes and photos, forms filled from photos of meters and type plates, suggested task lists, customer-facing work descriptions, quote requests from pasted emails or Urakkamaailma listings, billing check before invoicing, job status summary with a profitability warning, complaint handling with a reply draft, supplier invoices read from PDF and matched to purchase orders, sales demo from company info. Every draft is logged with its cost; monthly limit per company (Asetukset > Tekoäly) |
| Import | Customers and price lists from Excel or CSV in four steps (Asetukset > Tuonti): columns recognised from Finnish, Swedish and English headers or suggested by AI, preview of every row (new, update, unchanged, duplicate, error), saved column orders, templates, undo of a whole import. Customers are matched by Y-tunnus or name, products by product code, so a new supplier price list updates prices |
| Map | Työt > Kartta: open jobs (and customers) as pins coloured by status; a technician's day as a route with estimated drive times and a shorter order when there is one; the nearest technicians for a job; select an area and download its sites as CSV; move a pin found in the wrong place; navigate from a pin. Addresses are looked up in the background. Pro plan |
| Integrations | Asetukset > Integraatiot: accounting (Procountor, Visma Netvisor, Fennoa, Easor, Visma Fivaldi, Visma Nova, Talenom, Heeros Venda), invoicing and financing (Maventa, Ropo Capital) and payroll (Mepco, Tikon, Procountor, Talenom). Approved hours go to payroll as a CSV for a chosen period (unapproved ones are counted, not sent). Sales invoices go out as Finvoice 3.0 files (only new ones, each once per system); supplier e-invoices (Finvoice) come in as purchase invoices and link their purchase order; every transfer is logged. API credentials can be saved encrypted (Yritys) for live connections. Customers have an e-invoice address and operator |
| Customer feedback | On a job, send the customer a short survey by email or link: 1–5 stars, would they recommend (0–10) and a comment, answered once on the phone. Answers show on the job; Raportit shows the average, NPS and latest comments |
| Plans and billing | Kokeilu, Perus, Pro and Yritys (docs/PRICING.md). AI drafts use credits included in the plan, then bought packs, then automatic top-up up to the owner's ceiling. Asetukset > Paketti for the owner; Ylläpito > Laskutus shows each company's month, AI cost and margin, with a CSV for invoicing |
| Feature switches | Platform admins turn features on or off for all companies or one (Ylläpito > Ominaisuudet); for example the "mobile apps coming soon" note |

## Roles

| Role | Can |
| --- | --- |
| Owner (`OWNER`) | Everything, including users, company details and the audit log |
| Office (`OFFICE`) | Quotes, jobs, invoicing, purchase invoices, reports, approving hours |
| Technician (`TECHNICIAN`) | Own day, hours, materials, checklists, photos, extra work |
| Read-only (`READ_ONLY`) | Sees what the office sees; every change is refused |

Owner includes office and office includes technician, so access rules name the lowest role allowed (`@PreAuthorize("hasRole('OFFICE')")`).

## API

The REST API is versioned: `/api/v1/...`. The unversioned `/api/...` paths are an alias kept for older links and clients. The OpenAPI description is at `/api/v1/openapi.json`. Log in with `POST /api/v1/auth/login` and send the token as `Authorization: Bearer <token>`.

Other systems use the same API with an API key (Yritys plan): the company owner makes one in Asetukset > Rajapinta and sends it in the `X-Api-Key` header. A read key acts as a read-only user, a write key as an office user; keys cannot manage users, plans or keys. Webhooks POST JSON to an https address when an invoice is created or paid, a job is completed, a quote is accepted or a survey is answered. Each is signed: `X-Kentta-Signature: t=<unix time>,v1=<hex HMAC-SHA256 of "<t>.<body>" with the webhook's secret>`. Failed deliveries are retried after 1 min, 5 min, 30 min, 2 h and 12 h.

## Development

```bash
mvn test                         # backend tests on an in-memory H2 database
mvn spring-boot:run              # API on :8080, in-memory database with demo data
cd frontend && npm ci && npm test && npm run dev
```

Demo login: `admin@demo.local` / `admin123` (owner), `field@demo.local` / `field123` (technician).

### Tests on PostgreSQL

CI (`.github/workflows/ci.yml`) runs on every pull request: the backend tests on PostgreSQL 16 with the real Flyway migrations, and the frontend tests, lint, type check and build. To run the PostgreSQL tests locally:

```bash
createdb kentta_test             # owned by a user kentta / kentta, or set DB_URL, DB_USERNAME, DB_PASSWORD
mvn test -Dspring.profiles.active=pgtest
```

The test database is wiped at the start of each run.
