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
| `APP_PUBLIC_URL` | Your own domain, e.g. `https://app.kentta.fi`, if invite links should use it. Without it, links use the address the request came to. |
| `DB_URL` | A full JDBC URL instead of the separate `DB_*` parts. |
| `DB_SSL_MODE` | `require` to insist on SSL to the database. Default `prefer`. |
| `JWT_LIFETIME_HOURS` | Login lifetime. Default 12. |

Render sets `PORT`; the server listens on it.

### Own domain

In the service's **Settings > Custom Domains**, add e.g. `app.kentta.fi` and create the DNS record Render shows. Render issues the certificate. Then set `APP_PUBLIC_URL` to the new address.

### Backups

Paid Render PostgreSQL plans take daily backups. Check the retention for your plan in the database's **Recovery** tab, and test a restore before customers depend on it.

## Database migrations

Production builds and changes its schema only with Flyway, from `src/main/resources/db/migration` (SQL files, plus Java migrations in `src/main/java/db/migration`). Hibernate then validates the entities against it (`ddl-auto=validate`). Development and tests build the schema from the entities.

When you change an entity, add the next migration, e.g. `V10__site_diary.sql`. Never edit a migration that has run in production. `SchemaMigrationTest` fails if the entities and migrations disagree.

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

- Login returns a signed bearer token (HS256, 12 hours). The company always comes from the token (controllers take a `@CompanyId` parameter), never from a header or the host name.
- Five failed logins lock an email address for 15 minutes. The counter is kept in memory, per server instance.
- `/api/**` requires login, except login, sign-up, invite acceptance, the customer portal and the OpenAPI description. `/api/admin/**` and actuator endpoints other than `/actuator/health` are for owners. Everything else is the public website.
- Roles: see the README. Read-only users are refused every change (any method other than GET) in one place, `SecurityConfig`.
- The audit log (`audit_log`) records logins, failed logins, sign-ups, invites, user changes and company changes, with the user and IP address. Owners read it at `/api/v1/admin/audit-log`. Never log passwords, tokens or secrets in it.
- Stored secrets are encrypted with AES-256-GCM (`SecretCipher`), bound to their company.
- The demo data seed never runs with the `prod` profile.
