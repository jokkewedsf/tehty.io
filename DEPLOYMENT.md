# Deploying Kenttä

Kenttä runs in two ways:

| | Where | Data |
| --- | --- | --- |
| **Production** | Render, Frankfurt: one web service + PostgreSQL | Real companies, stored in PostgreSQL |
| **Portfolio demo** | GitHub Pages, from `main` | Seeded demo company, stored in each visitor's browser |

## Production on Render

`render.yaml` is a Render Blueprint. It creates:

- `kentta-db`: PostgreSQL in Frankfurt (`basic-256mb`).
- `kentta`: a Docker web service in Frankfurt (`starter`). The `Dockerfile` builds the website and bundles it into the Spring Boot server, so the one service serves both the website and the API (`/api/*`) on the same address. No proxy or CORS setup is needed.

### First deployment

1. In Render: **New > Blueprint**, connect GitHub, pick this repository and branch `main`.
2. Review the two resources and the plans, then **Apply**. Render generates `JWT_SECRET` and `APP_SECRET_KEY` and wires the database settings in.
3. Wait for the first deploy (about 5–10 minutes: it builds the website and the server). On first start Flyway creates the database schema.
4. Open the service's address (`https://kentta.onrender.com` or similar, shown in Render) and use **Luo yritystili** to create the first company.

Every push to `main` then deploys automatically. Database migrations run on start.

### Settings

Set by the Blueprint:

| Variable | Value |
| --- | --- |
| `SPRING_PROFILES_ACTIVE` | `prod` |
| `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD` | From `kentta-db` |
| `JWT_SECRET` | Generated. Signs login tokens; changing it logs everyone out. |
| `APP_SECRET_KEY` | Generated. Encrypts stored secrets such as integration credentials (at least 32 characters). The server does not start without it. Changing it makes stored secrets unreadable. |

Optional:

| Variable | When |
| --- | --- |
| `PLATFORM_ADMIN_EMAILS` | Your own login email(s), comma-separated: these users see **Ylläpito** and manage all companies. Sign up with the email first, then set it. |
| `RATE_LIMIT_ENABLED` | `false` to turn off request limits (on by default in production). |
| `APP_BASE_DOMAIN` | `tehty.io` to give every company its own address `<slug>.tehty.io` (needs wildcard DNS, below). Empty: everyone uses the service's one address. |
| `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD` | An SMTP server for welcome and other emails (choose an EU provider). Without `SPRING_MAIL_HOST`, emails are only logged. |
| `EMAIL_FROM` | Sender, default `Kenttä <noreply@tehty.io>`. The provider must allow it (SPF/DKIM for the domain). |
| `APP_PUBLIC_URL` | Your own domain, e.g. `https://app.kentta.fi`, if invite links should use it. Without it, links use the address the request came to. |
| `DB_URL` | A full JDBC URL instead of the separate `DB_*` parts. |
| `DB_SSL_MODE` | `require` to insist on SSL to the database. Default `prefer`. |
| `JWT_LIFETIME_HOURS` | Login lifetime. Default 12. |
| `ANTHROPIC_API_KEY` | Turns on the AI assistant (below). Without it, AI buttons are hidden and Ylläpito > Tekoäly says AI is not configured. |
| `AI_MODEL`, `AI_MONTHLY_LIMIT_EUR`, `AI_DEMO_MONTHLY_LIMIT_EUR` | Default model (`claude-opus-5-5`), and the default monthly AI limit per company (20 €) and per demo (3 €). |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | Lets users connect Google Calendar (below). Without them, Google shows as "not available yet". |
| `MICROSOFT_CLIENT_ID`, `MICROSOFT_CLIENT_SECRET` | Lets users connect Outlook / Microsoft 365 (below). |

Render sets `PORT`; the server listens on it.

### Company addresses: wildcard DNS and certificate

Every company gets `<slug>.tehty.io`. The server works out the company from the host name, so all of these names must reach the one web service over HTTPS:

1. **DNS:** at the DNS provider of `tehty.io`, point both `tehty.io` and the wildcard `*.tehty.io` at the Render service (the records Render shows when you add the domains).
2. **Render:** in the service's **Settings > Custom Domains**, add `tehty.io` and `*.tehty.io`, and create the extra record Render asks for to issue the wildcard certificate (certificate checks for wildcards are done over DNS). *Not verified from here:* check in Render's documentation that your plan supports wildcard domains.
3. **If Render cannot serve the wildcard:** put Cloudflare in front. Move `tehty.io`'s DNS to Cloudflare, add a proxied `*` record and `tehty.io` pointing to the Render service address, and use Cloudflare's edge certificate (it covers one level of subdomains, `*.tehty.io`).
4. Set `APP_BASE_DOMAIN=tehty.io` and redeploy. Until then, company addresses are off and everything works at the one address.

Check: `https://tehty.io` shows the login with **Luo yritystili**; after signing up, `https://<slug>.tehty.io` shows the company's name on its login page; `https://ei-ole.tehty.io` says the address has no company.

Reserved names (`www`, `app`, `api`, `admin`, `mail`, …) are never given to companies; see `CompanySlugs`.

### Calendar sync: Google and Microsoft

Every user can add a **calendar link** (Asetukset > Kalenteri) to any calendar app without any setup here. Connecting Google
or Outlook directly, which updates within minutes and shows busy times on the schedule, needs one app registration per
provider under the service's own accounts. Set `APP_PUBLIC_URL` to the main address (for example `https://tehty.io`) first:
the sign-in always returns there.

**Google**
1. In [Google Cloud Console](https://console.cloud.google.com/) create a project and enable **Google Calendar API**.
2. *OAuth consent screen*: External; app name Kenttä; support email; scopes `openid`, `email` and
   `https://www.googleapis.com/auth/calendar.events`. The calendar scope is "sensitive": until Google verifies the app
   (days to weeks), only listed test users can connect and their connections expire after 7 days.
3. *Credentials > Create OAuth client ID*: Web application; authorised redirect URI
   `https://tehty.io/api/v1/calendar/oauth/google/callback`.
4. Put the client id and secret in `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET`.

**Microsoft (Outlook, Microsoft 365)**
1. In [Microsoft Entra admin center](https://entra.microsoft.com/) > *App registrations* > *New registration*: accounts in
   any organisational directory and personal Microsoft accounts; redirect URI (Web)
   `https://tehty.io/api/v1/calendar/oauth/microsoft/callback`.
2. *Certificates & secrets*: a new client secret (it expires; note the date and renew it before).
3. *API permissions*: Microsoft Graph, delegated: `Calendars.ReadWrite`, `User.Read`, `offline_access`, `openid`, `email`.
   Some companies' IT only lets an admin approve new apps; their admin then consents once for the company.
4. Put the application (client) id and the secret value in `MICROSOFT_CLIENT_ID` and `MICROSOFT_CLIENT_SECRET`.

Visits are sent every 10 minutes and right after connecting. Tokens are encrypted with `APP_SECRET_KEY`.

### AI assistant

1. Create an API key in the Claude Console (console.anthropic.com > API keys), in an organization with billing set up.
2. Set it as `ANTHROPIC_API_KEY` on the Render service and redeploy.
3. Open Ylläpito > Tekoäly: it should say AI is in use. There you can switch features off, change a feature's model, effort or prompt, and see each company's monthly cost; change a company's limit from its row.

Each company's owner and office see their own use and every draft in Asetukset > Tekoäly. Cost per draft is typically 1–5 cents.

### Accounting and e-invoicing

Nothing to set up for file transfers: in Asetukset > Integraatiot the owner turns a system on, the office downloads new invoices as a ZIP of Finvoice files and imports them in the accounting system, and supplier e-invoices are imported as Finvoice files.

Live API connections need, per vendor, a partner or developer agreement and test credentials (Procountor, Visma Netvisor, Fennoa, Easor, Visma Fivaldi, Maventa). With those and the vendor's API documentation, each connection is added as its own adapter; credentials companies save are already stored encrypted with `APP_SECRET_KEY`.

### Map

The map (Työt > Kartta) works without settings: tiles come from OpenStreetMap and, in production, addresses are looked up from OpenStreetMap's public search one a second.

| Variable | When |
| --- | --- |
| `MAP_GEOCODER_CONTACT` | Your contact email: OpenStreetMap's search asks for one in each request. Set it. |
| `MAP_TILE_URL`, `MAP_ATTRIBUTION` | A tile provider for real traffic (OpenStreetMap's tiles are for light use), for example MapTiler or the National Land Survey of Finland's open background map with an API key in the URL. |
| `MAP_GEOCODER_URL` | Another Nominatim-compatible address search (paid or self-hosted) when there are many addresses. Empty in development: nothing is looked up. |

Only addresses are sent for lookup, never customer names.

### Customers' own domains

An owner adds e.g. `app.yritys.fi` in **Asetukset > Yrityksen osoite**. The app shows two DNS records for the customer to create: a TXT record `_kentta.app.yritys.fi` proving ownership, and a CNAME `app.yritys.fi → <slug>.tehty.io`. **Tarkista** looks the TXT record up; once found, the domain logs in to that company.

The certificate for a customer's domain is not issued by the app. Either add the domain in Render's **Custom Domains** (one per customer domain), or, with Cloudflare in front, use Cloudflare for SaaS custom hostnames, which issues certificates automatically (paid above its free allowance).

### Job files

Files added to jobs (photos, PDFs, drawings, complaint photos) are stored in PostgreSQL, so the database backup covers
them. Limits: 15 MB per file and `FILES_COMPANY_QUOTA_BYTES` per company (default 5 GB). Watch the database size on
Render; when companies store many photos, the next step is object storage (for example an S3-compatible EU bucket).

### Backups

Paid Render PostgreSQL plans take daily backups. Check the retention for your plan in the database's **Recovery** tab, and test a restore before customers depend on it.

## Oma palvelin: a company's own server

The Oma palvelin plan gives one company a server and database of its own. It is the same code and the same Docker image; only the settings differ.

1. In Render, create a new web service from this repository (or copy the Blueprint) and a new PostgreSQL database, both in the EU (Frankfurt) region. Name them after the customer, e.g. `kentta-asiakas` and `kentta-asiakas-db`.
2. Set the same environment variables as the main service, with **new** secrets (`JWT_SECRET`, `APP_SECRET_KEY`; never reuse the main service's), and:
   - `APP_SIGNUP_ENABLED=false`: nobody can create other companies on this server.
   - `APP_BASE_DOMAIN`: the customer's address, e.g. `asiakas.tehty.io` (a DNS record pointing to the new service) or their own domain.
   - `PLATFORM_ADMIN_EMAILS`: your own email, so you can create the company and support it.
3. Deploy. Log in at the new address as the platform admin, and in Ylläpito create the customer's company with its owner (the welcome email goes out as usual). Set its plan to **Oma palvelin**.
4. Moving existing data from tehty.io: the owner downloads the company's data under Asetukset > Tietosuoja > "Vie yrityksen tiedot" (a ZIP with one JSON file per table and the stored files). Customers and price lists can go straight into the new server with the import wizard (Asetukset > Tuonti); the full history is loaded from the JSON files by hand for now, as there is no import of the ZIP yet. Then the owner deletes the company on the main service (Asetukset > Tietosuoja > Poista yritys).
5. Updates: the service deploys from `main` like the main one. To agree update times with the customer, turn off auto-deploy for that service and deploy by hand.

Backups, logs and monitoring work as on the main service. Each own server is billed by Render separately, which is what the setup fee and the higher monthly price cover.

## Platform administration

Platform admins (`PLATFORM_ADMIN_EMAILS`) get the **Ylläpito** section at the service's main address:

- **Companies:** status, trial end, users and active users, jobs, invoicing this month, photo storage, last activity.
- **Uusi asiakas:** creates a company through the same provisioning flow as sign-up. The owner gets an email invite to choose a password; the invite link is also shown once, for when email is not set up yet.
- **Jäädytä / Palauta käyttöön:** a suspended company's users cannot log in, existing logins stop at once, and customer links and invites stop working. Data is kept.
- **Poista:** the company disappears at once (logins, address and links stop). It can be restored for 30 days; then a nightly job deletes all its data permanently. **Poista pysyvästi nyt** does it at once. Both need the company's name typed to confirm.
- **Kirjaudu käyttäjänä (support login):** opens the customer's app in a new tab as that user for 30 minutes, with a reason. The tab shows a support banner. The start, and every change made with it, are recorded in the company's own audit log and the platform log, under the admin's name. A support login has no platform rights.
- **Tapahtumaloki:** the platform's own log.

## Company isolation in the database

PostgreSQL row-level security keeps companies apart even if application code forgets a filter (migration `V10__Row_level_security`). Each request's company is passed to the database in the session setting `app.tenant_id`; code that looks across companies on purpose (login, sign-up, invite and portal links, provisioning, startup seeding, background jobs) sets `app.bypass_rls`. See `TenantScope`.

- The application must **not** connect as a database superuser: superusers skip row-level security. Render's database user is the owner, not a superuser, which is what we want.
- A new table needs its policy in its migration (`RowLevelSecurity.byTenantColumn`); `RowLevelSecurityTest` fails otherwise.
- Data migrations run with the bypass on (`spring.flyway.init-sqls`).
- In `psql`, run `set app.bypass_rls = 'on';` before looking at data, or you will see no rows.

## Database migrations

Production builds and changes its schema only with Flyway, from `src/main/resources/db/migration` (SQL files, plus Java migrations in `src/main/java/db/migration`). Hibernate then validates the entities against it (`ddl-auto=validate`). Development and tests build the schema from the entities.

When you change an entity, add the next migration, e.g. `V12__site_diary.sql`. Never edit a migration that has run in production. `SchemaMigrationTest` fails if the entities and migrations disagree.

After renaming or deleting a migration locally, run `mvn clean`: stale copies in `target/` otherwise make Flyway refuse to start.

## Running the production setup locally

```bash
createdb kentta
cd frontend && NEXT_PUBLIC_API_BASE=/api/v1 npm run build && cd ..
cp -r frontend/out src/main/resources/static     # what the Dockerfile does; ignored by git
mvn -DskipTests clean package
SPRING_PROFILES_ACTIVE=prod PORT=10000 DB_HOST=localhost DB_NAME=kentta \
  DB_USERNAME=... DB_PASSWORD=... JWT_SECRET="$(openssl rand -base64 32)" \
  APP_SECRET_KEY="$(openssl rand -base64 32)" \
  java -jar target/erp-backend-0.0.1-SNAPSHOT.jar
```

Open http://localhost:10000.

## Development

```bash
mvn spring-boot:run              # API on :8080 with an in-memory H2 database and demo data
cd frontend && npm run dev       # website on :3000
```

The website calls the API at `/backend/*` in development; put a proxy in front that forwards `/backend/*` to `http://localhost:8080/api/*`. Without one, the website falls back to the in-browser demo. Demo login: `admin@demo.local` / `admin123`.

## Portfolio demo on GitHub Pages

`.github/workflows/deploy-pages.yml` builds the website on every push to `main` and publishes it to GitHub Pages. There is no server behind it, so it always runs the in-browser demo: the seeded Nordic Service Oy, with edits kept in the visitor's browser. Sign-up is not available there.

## Security notes

- Login returns a signed bearer token (HS256, 12 hours). The company always comes from the token (controllers take a `@CompanyId` parameter). At a company's own address only its users can log in, and another company's token is refused.
- New companies are created by `ProvisioningService` (sign-up uses it): one transaction, an idempotency key (`Idempotency-Key` header on sign-up), and a log in `provisioning_runs`.
- Five failed logins lock an email address for 15 minutes. The counter is kept in memory, per server instance.
- Requests are limited per client address (`RateLimitFilter`): 10 logins a minute, 5 sign-ups an hour, 60 public-link requests and 600 other API requests a minute. Answers are 429 with `Retry-After`. Counters are per server instance.
- `/api/platform/**` is for platform admins only, and only at the main address (not at a company's address).
- `/api/**` requires login, except login, sign-up, invite acceptance, the customer portal and the OpenAPI description. `/api/admin/**` and actuator endpoints other than `/actuator/health` are for owners. Everything else is the public website.
- Roles: see the README. Read-only users are refused every change (any method other than GET) in one place, `SecurityConfig`.
- The audit log (`audit_log`) records logins, failed logins, sign-ups, invites, user changes and company changes, with the user and IP address. Owners read it at `/api/v1/admin/audit-log`. Never log passwords, tokens or secrets in it.
- Stored secrets are encrypted with AES-256-GCM (`SecretCipher`), bound to their company.
- API keys are stored only as SHA-256 hashes; webhook secrets are encrypted with `SecretCipher`. Webhooks may only point to public https addresses, checked when saved and before each delivery, so loopback, private and cloud-metadata addresses are refused. A host name that is re-pointed between that check and the connection is a remaining, small risk.
- The demo data seed never runs with the `prod` profile.

## Data protection (GDPR)

- **Company export:** the owner downloads everything under Asetukset > Tietosuoja: one JSON file per table holding the company's rows, the stored job files, and a short description. Passwords, key hashes, one-time links and encrypted credentials are left out. Every export is logged.
- **Personal data:** every user can download their own data (profile, hours, absences, expense claims, pay details, their entries in the event log) as JSON.
- **Deleting a company:** the owner types the company's name to confirm. The company and its users stop working at once. A platform admin can restore it for 30 days (Ylläpito); after that the nightly job removes all its rows for good. Demo companies cannot be deleted this way; they expire by themselves.
- **Data residency:** keep the Render service and database in the Frankfurt (EU) region, and choose EU providers for email and backups.

## Monitoring

- **Ylläpito > Seuranta** (platform admins): requests, server errors and slow requests (over 2 s) per company for today, 7, 30 or 90 days, plus open server errors grouped by cause. The same bug is one row with a count; "Merkitse korjatuksi" closes it, and it reopens if it happens again.
- **Request id:** every answer has an `X-Request-Id` header. An error row shows the id, so you can find the matching lines in the log.
- **Logs:** in production every log line is one JSON object (Elastic Common Schema) with `requestId`, `tenantId` and `userId` when known. Render's log view and any log service that reads JSON can filter by them.
- **Health:** `/actuator/health` for Render's health check.
- **Kept for:** daily usage 13 months, fixed errors 90 days (cleaned nightly).
- **Not included:** alerts by email or phone, and an external error tracker such as Sentry. Render can alert when the service is down; for error alerts, a Sentry account (EU region) can be added later.

## Bank payments (Laskut > Tuo tiliote)

The office downloads the account statement from the online bank and imports it. Supported: ISO 20022 statements and notifications (camt.053, camt.054, XML) and the Finnish reference payment file (viitesiirto, 90-character records). Payments are matched by reference number (Finnish or RF); a preview comes first. Each payment is booked once (by the bank's archive id), so importing the same file twice is safe. Partial payments add up; the invoice turns paid when the total is covered. Payments with no matching invoice are kept as unmatched.

A live bank connection (an account information service under PSD2) can later feed the same matching without files; it needs an agreement with a licensed provider.

## Text messages (SMS)

Customers can get two messages: "on the way" (the technician taps "Ilmoita tulosta" on the job card and picks 10–45 min) and, if the company turns it on under Asetukset > Työaika ja työt, a reminder at 17.00 the evening before a visit with the time and address. Messages go to the customer card's mobile number; landlines are refused. The sender name is the company's own (up to 11 plain letters) or its name shortened.

Set `SMS_PROVIDER` on the server:

| Value | Also set | Notes |
|---|---|---|
| `log` (default) | – | Nothing is sent; messages are written to the log. |
| `gatewayapi` | `SMS_API_TOKEN` | GatewayAPI (EU). |
| `twilio` | `SMS_ACCOUNT_SID`, `SMS_API_TOKEN` | Twilio. |

Messages are queued and sent in the background with retries; each job's messages are listed at `GET /api/v1/projects/{id}/sms`. Both providers' requests follow their public REST APIs as I know them and have only been tested against a local stand-in, so send a test message before going live. SMS costs per message: decide whether plans include a quota.

## Construction site reporting (rakentamisilmoitus)

Job page > Rakentamisilmoitus (office): the shared construction site's details (site identifier, address, builder, main contractor, project value), subcontracts with the amount invoiced per month, and workers from other companies. For a chosen month Kenttä builds the report: own staff from the hours logged on the job (first and last day on the site, hours this month, tax number from Asetukset > Palkat), the outside workers and the subcontracts active that month, and the due date (the 5th of the second month after). It lists what is missing (tax numbers, business IDs, the site identifier) and exports a CSV.

Kenttä does not file the report. The official file format and the Tax Administration's interface were not available while building this; once the specification is at hand, the same report can be written in the official format or sent through the interface. Check the reporting rules (threshold, deadlines, fields) with the Tax Administration before relying on this.

## Zapier

`integrations/zapier` is a Zapier app: instant triggers (new invoice, invoice paid, job completed, quote accepted, survey answered), "Luo asiakas", "Luo työ" and "Etsi asiakas". Customers connect it with their Kenttä address and a write-access API key (Yritys plan). Triggers subscribe through `POST /api/v1/hooks` and unsubscribe with `DELETE /api/v1/hooks/{id}`; the subscriptions appear among the company's webhooks. Publishing needs a Zapier developer account: see `integrations/zapier/README.md`.

## Setting up a sold customer (Ylläpito > Käyttöönotto)

1. Ylläpito > Uusi asiakas: company name, Y-tunnus, owner. Kenttä creates the company, its address (`<nimi>.tehty.io`) and the owner's invite.
2. "Jatka käyttöönottoon" (or the customer's panel > Käyttöönotto): paste what you have about the client — website text, emails, price lists, customer and staff lists. "Lue tiedot tekoälyllä" turns it into a draft (Claude; needs `ANTHROPIC_API_KEY`); "Hae kaupparekisteristä" fills the official name and address from the Y-tunnus. Or "Täytä itse".
3. Check and edit the draft: company details, industry (optional starter set of typical work types and materials), work types and prices, materials, customers, users.
4. "Vie asiakkaan Kenttään" writes it all in one go and shows invite links for the users. Running it again updates prices and skips customers that already exist. Values that don't pass the checks (IBAN, postcode, email, Y-tunnus) are listed and left out.

## Native apps (iPhone, Android)

`mobile/` wraps the web app with Capacitor; see `mobile/README.md` for building and publishing. Server settings, all optional until the apps exist (without them push notifications are only logged):

| Setting | For |
|---|---|
| `FCM_PROJECT_ID`, `FCM_SERVICE_ACCOUNT_JSON` | Android push (Firebase Cloud Messaging) |
| `APNS_KEY_ID`, `APNS_TEAM_ID`, `APNS_PRIVATE_KEY`, `APNS_TOPIC`, `APNS_SANDBOX` | iPhone push (Apple) |
| `APP_IOS_APP_ID`, `APP_ANDROID_PACKAGE`, `APP_ANDROID_SHA256` | App links: the "Yhdistä puhelin" QR opens the app |

The API accepts calls from the apps' own origins (`capacitor://localhost`, `https://localhost`). Notifications: a technician's new or changed visit; new customer complaints and customers' answers to extra work go to the office.
