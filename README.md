# Kenttä

Kenttä is an operations system (toiminnanohjausjärjestelmä) for Finnish construction, plumbing/HVAC and electrical contractors: quotes, jobs, scheduling, hours, materials, project cost tracking by Talo80 code, purchase invoices and Finnish invoicing.

- **Backend:** Java 17, Spring Boot 3, PostgreSQL with Flyway migrations (`src/`)
- **Frontend:** Next.js static export (`frontend/`), bundled into the backend for production
- **Hosting:** Render, Frankfurt (`render.yaml`); a browser-only demo on GitHub Pages

See [DEPLOYMENT.md](DEPLOYMENT.md) for running and deploying it.

## Features

| Area | What it does |
| --- | --- |
| Companies and users | Self-serve sign-up with business ID check; admins invite users with one-time links; admin and field worker roles; login tokens |
| Company settings | Address, contact details, IBAN/BIC, payment term; work types with hourly and cost rates |
| Customers and quotes | Quotes priced from work type rates and the company's materials; customer portal where the customer accepts or rejects; quote to job |
| Jobs | Job sheet, dispatch calendar, My Day on the phone with timer, photos, checklist and customer signature |
| Hours | Logged on the job or by timer; weekly hours view with admin approval |
| Cost tracking | Budget lines per job by Talo80 code; hours, materials and purchase invoices booked to them; budget vs actual |
| Purchase invoices | Supplier invoices (incl. construction reverse charge) split over jobs and budget lines; duplicate check |
| Invoicing | Invoice from a job's unbilled hours and materials; Finnish reference number and bank barcode; PDF; household tax credit estimate |
| Reports | Open, overdue and paid invoices; every job's costs, invoicing and margin |

Field workers see their work tools only; quotes, invoices, reports and purchase invoices are for admins.

## Development

```bash
mvn test                         # backend tests
mvn spring-boot:run              # API on :8080, in-memory database with demo data
cd frontend && npm ci && npm test && npm run dev
```

Demo login: `admin@demo.local` / `admin123` (admin), `field@demo.local` / `field123` (field worker).
