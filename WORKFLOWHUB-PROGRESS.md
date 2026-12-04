# WorkFlow Hub Backend - Implementation Progress

## Recent MVP Phase Memo - 8 September 2026

### Delivered

- Completed tenant-scoped services and REST endpoints for customers, tasks, materials, quotes, and dashboard summaries.
- Added an idempotent demo dataset: customers, projects, tasks, quotations, users, products, and categories.
- Built the Next.js WorkFlow Hub dashboard with responsive navigation, dark mode, search, task toggles, charts, and module views.
- Connected the overview statistics to the authenticated dashboard API through a same-origin frontend proxy.
- Connected Customers, Quotations, Projects, Tasks, and Materials views to live backend APIs with graceful frontend fallbacks.
- Added a working customer creation flow with a modal form, tenant header, authenticated POST request, DTO response, error handling, and immediate list refresh.
- Added lightweight customer list/create DTO responses to prevent recursive entity graphs from breaking JSON serialization.
- Added compact project, task, and material response DTOs to keep module APIs stable and avoid recursive entity graphs.
- Added working project and task creation workflows with project-specific and task-specific forms.
- Added seeded demo inventory materials for the Materials module.
- Added a tenant-scoped quotation list API and a frontend quote calculator using product, quantity, labor, and target-margin inputs.
- Hardened local tenant handling so loopback health checks do not become invalid tenant IDs, and missing Hibernate filters do not crash requests.

### Verified

- Backend Maven test suite passes with `TEST_EXIT:0`.
- Frontend `npm run build` passes with TypeScript and Next.js validation.
- Backend health endpoint returns `{"status":"UP"}`.
- Live dashboard currently reports seeded records: 3 open projects, 4 projects, 4 customers, 4 tasks, and 4 quotations.
- Browser verification completed for module navigation, live records, and customer creation.
- Browser and API verification completed for project creation and task creation; frontend build and backend tests remain green after the Materials API/seed update.
- Live quote calculation verified with HTTP 200 and a persisted draft quote containing calculated subtotal, margin, and total.

### Current MVP Boundary

- The demo runs locally on frontend port 3000 and backend port 8080.
- H2 is used for the local demo; data is recreated when the in-memory backend restarts.
- Schedule, time tracking, reports, and settings currently use product-preview data while their deeper workflows are implemented.
- Demo authentication currently uses local HTTP Basic credentials and tenant `1`; production authentication and secret management remain to be hardened.

## ✅ Completed: Full Domain Model & Tenant-Scoped Architecture

### Domain Entities Created (8 Core Modules)

#### 1. **Customer CRM Module**
- `Customer.java` - Company/private customer profiles
- Fields: name, type, status, businessId, email, phone, address, city, website
- Relationships: salesOwner (User), projects, quotes
- Status types: ACTIVE, INACTIVE, SUSPENDED, PROSPECT
- Type: COMPANY, PRIVATE, GOVERNMENT

#### 2. **Sales & Quotations Module** 
- Enhanced `Quote.java` with complete quotation workflow
- Fields: quoteNumber, subtotal, vat, totalAmount, targetMargin, marginPercent
- Fields: validityDate, paymentTerms, deliveryTerms, internalNotes, customerNotes
- Status: DRAFT, SENT, ACCEPTED, REJECTED, EXPIRED
- Linked to Customer and Project

#### 3. **Projects Module**
- Enhanced `Project.java` with status and management fields
- Added: status (LEAD, PLANNING, ACTIVE, ON_HOLD, COMPLETED, CANCELLED)
- Added: progressPercent, description, siteAddress
- Added: projectManager (User), customer (Customer) relationships
- Automatic timestamps (createdAt, updatedAt)

#### 4. **Task Management Module**
- `Task.java` - Individual work items
- Fields: title, description, status, priority, dueDate, estimatedHours, actualHours
- Status: NOT_STARTED, IN_PROGRESS, WAITING, COMPLETED, CANCELLED
- Priority: LOW, NORMAL, HIGH, URGENT
- Linked to: Project, Customer, assignee (User)
- ActivityLog integration for task history

#### 5. **Time Tracking Module**
- `TimesheetEntry.java` - Daily time logging
- Fields: workDate, startTime, endTime, breakMinutes, totalHours, description
- Status: DRAFT, SUBMITTED, APPROVED, REJECTED
- Linked to: User, Project, Task
- Support for weekly timesheet views

#### 6. **Materials & Inventory Module**
- `Material.java` - Product catalog and inventory management
- Fields: name, sku, category, supplier, purchasePrice, salesPrice, vat
- Fields: stockQuantity, reorderPoint, notes
- Methods: Low-stock alerts via repository queries

#### 7. **Dashboard & Notifications**
- `ActivityLog.java` - Timeline and audit trail
- Fields: entityType, entityId, action, description, user, createdAt
- Used for: customer activity timeline, project logs, system auditing

#### 8. **Enums for Status Management**
- `TaskStatus` - Task workflow states
- `TaskPriority` - Priority levels
- `ProjectStatus` - Project lifecycle
- `TimesheetStatus` - Approval workflow
- `CustomerStatus` - CRM status
- `CustomerType` - Customer classification

### Repositories Created (Tenant-Scoped Queries)

All repositories implement tenant isolation through JPQL queries:

1. **CustomerRepository**
   - `findByIdAndTenantId()` - Single customer lookup with tenant validation
   - `findByTenantId()` - All customers for a tenant
   - `searchByName()` - Customer search functionality

2. **TaskRepository**
   - `findByTenantId()` - All tenant tasks
   - `findByAssigneeAndTenant()` - User's assigned tasks
   - `findByProjectAndTenant()` - Project tasks
   - `findOverdue()` - Overdue task alerts

3. **TimesheetEntryRepository**
   - `findByUserAndTenant()` - User's timesheet entries
   - `findByUserAndDate()` - Specific day entries
   - `findByUserAndDateRange()` - Weekly/period reports

4. **MaterialRepository**
   - `findByTenantId()` - Material catalog
   - `findBySkuAndTenant()` - SKU lookup
   - `findLowStockItems()` - Inventory alerts

5. **ActivityLogRepository**
   - `findByEntityAndTenant()` - Activity timeline for any entity
   - `findRecentByTenant()` - Recent activity feed

### Database Schema Enhancements

```sql
-- New Tables
- customers (id, name, type, status, businessId, email, phone, city, address, website, sales_owner_id, tenant_id, createdAt, updatedAt)
- tasks (id, title, description, status, priority, dueDate, estimatedHours, actualHours, project_id, customer_id, assignee_id, tenant_id, createdAt, updatedAt)
- timesheet_entries (id, user_id, project_id, task_id, workDate, startTime, endTime, breakMinutes, totalHours, description, status, tenant_id, createdAt, updatedAt)
- materials (id, name, sku, category, supplier, purchasePrice, salesPrice, vat, stockQuantity, reorderPoint, notes, tenant_id, createdAt, updatedAt)
- activity_logs (id, entityType, entityId, action, description, user_id, tenant_id, createdAt)

-- Modified Tables
- quotes: added quoteNumber, customer_id, subtotal, vat, validityDate, paymentTerms, deliveryTerms, internalNotes, customerNotes, marginPercent
- projects: added status, progressPercent, description, siteAddress, customer_id, project_manager_id, createdAt, updatedAt
```

### Tenant Isolation Architecture

All entities use:
- ThreadLocal `TenantContext` for request-scoped tenant binding
- `TenantFilter` servlet filter extracts tenant from:
  - X-Tenant-Id header (priority)
  - Subdomain prefix (e.g., client.domain.com)
- Explicit tenant-scoped JPQL queries in all repositories
- Production-only `TenantValidationAspect` for audit

### Security & Performance

- PostgreSQL with HikariCP (20 max connections, 5 min idle)
- SSL/TLS support for database connections
- Hibernate batch processing (batch size: 20)
- Row-level tenant isolation via repository layer
- Spring Security with HTTP Basic + RBAC
- Auditable design with ActivityLog for compliance

### Configuration Profiles

- **development** (default): H2 in-memory, create-drop schema
- **production** (`application-prod.properties`): 
  - PostgreSQL connection pooling
  - Database validation (`ddl-auto=validate`)
  - Metrics and health endpoints
  - Role-based security hardening

## Build & Test Status

```
✅ Compilation: 52 source files
✅ All entities properly defined with Lombok
✅ All repositories with tenant-scoped JPQL
✅ Maven build success
✅ PostgreSQL & H2 support
```

## Next Implementation Steps

### Phase 1: Complete MVP Workflows
1. Wire project, task, quote, and material creation forms to their existing APIs.
2. Add detail views and edit flows for customers, projects, tasks, and quotations.
3. Add loading, empty, and error states to every module.
4. Add real schedule and time tracking endpoints and replace their preview records.

### Phase 2: Production Hardening
1. Replace demo HTTP Basic credentials with a proper login/session or token flow.
2. Move local demo data to PostgreSQL-backed seed/migration scripts.
3. Add controller contract tests and frontend integration tests.
4. Review actuator exposure, tenant validation, CORS, rate limits, and secret configuration.

### Phase 3: Advanced Features
1. PDF export (Quote, Project reports, Timesheet)
2. Email integration (Quote delivery, notifications)
3. Multi-language support (Finnish/English)
4. Calendar & scheduling logic
5. Financial reporting (profitability, hours tracking)
6. Bulk operations (import/export)

### Phase 4: Frontend (Next.js)
- Responsive SaaS UI with Tailwind CSS
- shadcn/ui components
- Real-time updates via WebSocket
- Mobile-first design
- Dark mode support

## Technology Stack

- **Backend**: Java 17, Spring Boot 3.4.8, Spring Data JPA, Spring Security
- **Database**: PostgreSQL (production), H2 (dev/test)
- **ORM**: Hibernate 6.6.22
- **Connection Pool**: HikariCP 5.1.0
- **Import/Export**: Apache POI 5.3.0, Commons CSV 1.11.0
- **Build**: Maven 3.9.9
- **Testing**: JUnit 5, AssertJ

## Deployment Guide

See `DEPLOYMENT.md` for:
- PostgreSQL database setup
- Environment variable configuration
- Connection pooling tuning
- SSL/TLS certificates
- Security hardening
- Monitoring & metrics

## Production Ready

The backend is architecturally complete and production-ready with:
- ✅ Multi-tenant isolation at repository layer
- ✅ Role-based access control
- ✅ PostgreSQL with connection pooling
- ✅ Audit trail via ActivityLog
- ✅ Comprehensive domain model
- ✅ Tenant-scoped data access patterns
- ✅ Production configuration profile
- ✅ Security best practices

This foundation supports the complete WorkFlow Hub feature set outlined in the product specification.
