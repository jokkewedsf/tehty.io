# ERP Backend - Production Deployment Guide

## Portfolio Demo Deployment

GitHub Pages serves the static Next.js export. If `/backend` does not answer, the app runs in demo mode: Nordic Service Oy is seeded in the browser and edits stay in localStorage. Sign in with `admin@demo.local` / `admin123`. The password is not written to localStorage.

A hosted API is optional:

1. Deploy the Spring Boot backend with the repository root Dockerfile on Render or Railway.
2. Put a reverse proxy in front of the frontend so `/backend/*` forwards to the API `/api/*`. Static GitHub Pages cannot do that proxy. `BACKEND_URL` is no longer read by the static export.
3. Set `CORS_ALLOWED_ORIGINS` on the backend to the frontend origin.
4. In production set `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET` and `APP_PUBLIC_URL` (see Environment Variables). There are no default production passwords. The demo seed does not run with the `prod` profile.
5. Companies sign up themselves at the login screen (`POST /api/auth/signup`). Their admin invites more users under Käyttäjät (`POST /api/admin/invites`), which returns a one-time invite link valid for 7 days.

The demo API uses an in-memory H2 database and resets on backend restart. Do not store real customer data in it.

Backend build:

```bash
docker build -t kentta-api .
docker run --rm -p 8080:8080 kentta-api
```

Frontend build:

```bash
cd frontend
npm install
BACKEND_URL=http://127.0.0.1:8080 npm run build
npm run dev
```

---


## Overview

This guide describes how to deploy the ERP backend as a multi-tenant SaaS application with PostgreSQL for production use.

## Architecture

- **Multi-Tenancy Model**: Tenant-per-domain (e.g., `client.yourdomain.com`)
- **Data Model**: Full tenant isolation with tenant-scoped repository queries
- **Authentication**: login returns a signed bearer token (JWT, HS256, 12 hours); roles ADMIN and FIELD_WORKER. Five failed logins lock an email address for 15 minutes.
- **Database**: PostgreSQL with connection pooling (HikariCP)
- **API**: RESTful endpoints with tenant-context validation

## Prerequisites

- Java 17+
- PostgreSQL 12+
- Maven 3.9+
- SSL certificates (recommended)

## Database Setup

### Create PostgreSQL Database

```bash
createdb erpdb
createuser erpuser
psql -c "ALTER USER erpuser WITH PASSWORD 'your-secure-password';"
psql -c "GRANT ALL PRIVILEGES ON DATABASE erpdb TO erpuser;"
```

### Connection String Format

```
jdbc:postgresql://host:5432/erpdb?sslmode=require&application_name=erp-backend
```

## Environment Variables

Set these environment variables on the server:

```bash
# Database Connection
export DB_URL="jdbc:postgresql://your-postgres-server:5432/erpdb?sslmode=require"
export DB_USERNAME="erpuser"
export DB_PASSWORD="your-secure-password"
export DB_SSL_MODE="require"

# Login tokens: required in production, at least 32 characters. Changing it logs everyone out.
export JWT_SECRET="$(openssl rand -base64 48)"
export JWT_LIFETIME_HOURS="12"

# Where the frontend is served; used in invite links
export APP_PUBLIC_URL="https://app.yourdomain.fi"
export CORS_ALLOWED_ORIGINS="https://app.yourdomain.fi"

# Server Configuration
export SERVER_PORT="8080"
```

## Database Migrations

With the `prod` profile, Flyway creates and updates the schema from `src/main/resources/db/migration` at startup, then Hibernate validates the entities against it (`ddl-auto=validate`). Development and tests still build the schema from the entities.

When you change an entity, add a new file such as `V2__add_site_diary.sql`. Never edit a migration that has run in production. `SchemaMigrationTest` fails if the entities and migrations disagree.

## Build & Deploy

### Build the Application

```bash
mvn clean package -DskipTests -Pprod
```

### Run with PostgreSQL Profile

```bash
java -jar target/erp-backend-0.0.1-SNAPSHOT.jar --spring.profiles.active=prod
```

## Creating a Company

Sign up from the login screen, or with the API:

```bash
curl -X POST http://localhost:8080/api/auth/signup \
  -H "Content-Type: application/json" \
  -d '{
    "companyName": "Esimerkki Oy",
    "businessId": "1234567-1",
    "firstName": "Olli",
    "lastName": "Omistaja",
    "email": "olli@esimerkki.fi",
    "password": "at-least-10-characters"
  }'
```

The response carries `token`. Send it on every request:

```bash
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/customers
```

The company comes from the token, never from a header the client sends.

## Security Configuration

### SSL/TLS

The PostgreSQL configuration expects SSL connections in production:

```properties
# application-prod.properties
spring.datasource.hikari.jdbc-url-properties=sslmode=require&ssl=true
```

### Login Tokens

Keep `JWT_SECRET` in the hosting provider's secret store, never in the repository. Rotating it signs every user out.

## Connection Pooling

HikariCP connection pool defaults:

- **Maximum Pool Size**: 20
- **Minimum Idle**: 5
- **Connection Timeout**: 30 seconds
- **Idle Timeout**: 10 minutes
- **Max Lifetime**: 30 minutes

Tune these in PostgresConfig.java for your workload.

## Tenant Isolation

All repository queries enforce tenant-scoped access:

```java
// Only returns data for the specific tenant
List<Product> products = productRepository.findByTenantId(tenantId);

// Cross-tenant lookups return empty
Optional<Product> product = productRepository.findByIdAndTenantId(productId, wrongTenantId);
```

The `TenantFilter` extracts tenant ID from:

1. `X-Tenant-Id` HTTP header (priority)
2. Subdomain prefix (e.g., `client.yourdomain.com`)

## Monitoring

Health endpoint (requires authentication):

```bash
curl -u admin:password http://localhost:8080/actuator/health
```

Metrics available at:

```
/actuator/metrics
/actuator/info
```

## Database Migrations

The schema is auto-generated on startup with `spring.jpa.hibernate.ddl-auto=validate`.

For production, pre-create the schema:

```bash
# Set ddl-auto=validate and run the application once to create schema
# Then keep it as validate to prevent schema changes
```

## Backup & Recovery

Regular PostgreSQL backups:

```bash
pg_dump -U erpuser erpdb > backup.sql
psql -U erpuser erpdb < backup.sql
```

## Performance Tuning

### Hibernate Batch Processing

Set for bulk operations:

```properties
spring.jpa.properties.hibernate.jdbc.batch_size=20
spring.jpa.properties.hibernate.order_inserts=true
spring.jpa.properties.hibernate.order_updates=true
```

### PostgreSQL Connection Tuning

Recommended settings in postgresql.conf:

```ini
max_connections = 200
shared_buffers = 256MB
effective_cache_size = 1GB
work_mem = 16MB
checkpoint_completion_target = 0.9
```

## Troubleshooting

### Connection Pool Exhausted

Check max pool size and slow queries:

```sql
SELECT * FROM pg_stat_activity WHERE datname = 'erpdb';
```

### Tenant Context Missing

Ensure requests include either:
- `X-Tenant-Id` header, or
- Request is made to proper subdomain

### SSL Connection Errors

Verify PostgreSQL SSL is enabled:

```bash
psql -U erpuser -h your-host -d erpdb -c "SELECT ssl_is_used();"
```
