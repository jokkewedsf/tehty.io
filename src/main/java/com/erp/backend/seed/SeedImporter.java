package com.erp.backend.seed;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.erp.backend.controllers.ProjectController;
import com.erp.backend.entities.Customer;
import com.erp.backend.entities.ExtraWork;
import com.erp.backend.entities.Invoice;
import com.erp.backend.entities.JobMaterial;
import com.erp.backend.entities.Material;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.ProjectBudgetLine;
import com.erp.backend.entities.ProjectInstalment;
import com.erp.backend.entities.Quote;
import com.erp.backend.entities.Task;
import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.TimesheetEntry;
import com.erp.backend.entities.User;
import com.erp.backend.entities.WorkType;
import com.erp.backend.enums.BillingMode;
import com.erp.backend.enums.CostType;
import com.erp.backend.enums.CustomerStatus;
import com.erp.backend.enums.CustomerType;
import com.erp.backend.enums.InvoiceStatus;
import com.erp.backend.enums.ProjectStatus;
import com.erp.backend.enums.QuoteStatus;
import com.erp.backend.enums.Role;
import com.erp.backend.enums.TaskPriority;
import com.erp.backend.enums.TaskStatus;
import com.erp.backend.repositories.CustomerRepository;
import com.erp.backend.repositories.InvoiceRepository;
import com.erp.backend.repositories.JobMaterialRepository;
import com.erp.backend.repositories.ProjectBudgetLineRepository;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.QuoteRepository;
import com.erp.backend.repositories.TaskRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.repositories.UserRepository;
import com.erp.backend.repositories.WorkTypeRepository;
import com.erp.backend.services.ContractBillingService;
import com.erp.backend.services.FinnishMoney;
import com.erp.backend.services.InvoiceService;
import com.erp.backend.services.MaterialService;
import com.erp.backend.services.PortalService;
import com.erp.backend.services.ProjectNumbers;
import com.erp.backend.services.QuoteCalculationService;
import com.erp.backend.services.TimesheetService;
import com.erp.backend.services.WorkTypeService;
import com.erp.backend.tenancy.TenantScope;

/**
 * Imports a validated {@link TenantSeed} into an existing company (which already has its owner), in
 * one transaction: either everything is created or nothing. Uses the same services as the app, so
 * numbers, totals and invoice lines come out exactly as if the records had been entered by hand.
 */
@Service
public class SeedImporter {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final TenantRepository tenants;
    private final UserRepository users;
    private final CustomerRepository customers;
    private final ProjectRepository projects;
    private final ProjectBudgetLineRepository budgetLines;
    private final JobMaterialRepository jobMaterials;
    private final WorkTypeRepository workTypeRepository;
    private final QuoteRepository quotes;
    private final TaskRepository tasks;
    private final InvoiceRepository invoices;
    private final WorkTypeService workTypes;
    private final MaterialService materials;
    private final TimesheetService timesheets;
    private final InvoiceService invoicing;
    private final ContractBillingService billing;
    private final QuoteCalculationService quoting;
    private final PortalService portal;
    private final PasswordEncoder passwords;
    private final ObjectMapper json;

    public SeedImporter(TenantRepository tenants, UserRepository users, CustomerRepository customers, ProjectRepository projects,
                        ProjectBudgetLineRepository budgetLines, JobMaterialRepository jobMaterials,
                        WorkTypeRepository workTypeRepository, QuoteRepository quotes, TaskRepository tasks,
                        InvoiceRepository invoices, WorkTypeService workTypes, MaterialService materials,
                        TimesheetService timesheets, InvoiceService invoicing, ContractBillingService billing,
                        QuoteCalculationService quoting, PortalService portal, PasswordEncoder passwords, ObjectMapper json) {
        this.tenants = tenants;
        this.users = users;
        this.customers = customers;
        this.projects = projects;
        this.budgetLines = budgetLines;
        this.jobMaterials = jobMaterials;
        this.workTypeRepository = workTypeRepository;
        this.quotes = quotes;
        this.tasks = tasks;
        this.invoices = invoices;
        this.workTypes = workTypes;
        this.materials = materials;
        this.timesheets = timesheets;
        this.invoicing = invoicing;
        this.billing = billing;
        this.quoting = quoting;
        this.portal = portal;
        this.passwords = passwords;
        this.json = json;
    }

    /** What was created, for logs and tests. */
    public record Summary(int people, int customers, int jobs, int hours, int invoices, int quotes, int tasks) {
    }

    @Transactional
    public Summary importInto(long tenantId, TenantSeed seed) {
        SeedValidator.requireValid(seed);
        return TenantScope.asSystem(() -> new Run(tenantId, seed).execute());
    }

    /** One import; holds the keys resolved so far. */
    private final class Run {
        private final long tenantId;
        private final TenantSeed seed;
        private final LocalDate today = LocalDate.now();
        private Tenant tenant;
        private User owner;
        private final Map<String, User> people = new HashMap<>();
        private final Map<String, WorkType> workTypeByCode = new HashMap<>();
        private final Map<String, Material> materialBySku = new HashMap<>();
        private final Map<String, Customer> customerByKey = new HashMap<>();
        private final Map<String, Project> jobByKey = new HashMap<>();
        private int hours;
        private int invoiceCount;

        Run(long tenantId, TenantSeed seed) {
            this.tenantId = tenantId;
            this.seed = seed;
        }

        Summary execute() {
            tenant = tenants.findById(tenantId).orElseThrow(() -> new IllegalArgumentException("Yritystä ei löydy"));
            owner = users.findByTenant(tenantId).stream().filter(user -> user.getRole() == Role.OWNER).findFirst()
                .orElseThrow(() -> new IllegalStateException("Yrityksellä ei ole omistajaa"));
            people.put("owner", owner);
            company();
            workTypes();
            list(seed.materials()).forEach(material -> materialBySku.put(material.sku(), materials.createMaterial(tenantId,
                material.name(), material.sku(), material.category(), material.purchasePrice(), material.salesPrice(),
                FinnishMoney.VAT_RATE.multiply(new BigDecimal("100")), material.stock() == null ? BigDecimal.TEN : material.stock(),
                BigDecimal.valueOf(5))));
            list(seed.people()).forEach(this::person);
            list(seed.customers()).forEach(this::customer);
            list(seed.jobs()).forEach(this::job);
            list(seed.quotes()).forEach(this::quote);
            list(seed.tasks()).forEach(this::task);
            return new Summary(list(seed.people()).size(), customerByKey.size(), jobByKey.size(), hours, invoiceCount,
                list(seed.quotes()).size(), list(seed.tasks()).size());
        }

        private void company() {
            TenantSeed.Company company = seed.company();
            if (company.streetAddress() != null) tenant.setStreetAddress(company.streetAddress());
            if (company.postalCode() != null) tenant.setPostalCode(company.postalCode());
            if (company.city() != null) tenant.setCity(company.city());
            if (company.email() != null) tenant.setEmail(company.email());
            if (company.phone() != null) tenant.setPhone(company.phone());
            // Invoices need an account; a demo gets the demo account, which the app labels as such.
            tenant.setIban(company.iban() != null ? company.iban().replace(" ", "") : FinnishMoney.DEMO_IBAN);
            if (company.paymentTermDays() != null) tenant.setPaymentTermDays(company.paymentTermDays());
            if (company.logoDataUrl() != null) tenant.setLogoDataUrl(company.logoDataUrl());
            tenants.save(tenant);
        }

        private void workTypes() {
            if (list(seed.workTypes()).isEmpty()) {
                workTypeRepository.findByTenantId(tenantId).forEach(type -> workTypeByCode.put(type.getCode(), type));
                return;
            }
            // The seed's work types replace the defaults created with the company (nothing uses them yet).
            workTypeRepository.deleteAll(workTypeRepository.findByTenantId(tenantId));
            workTypeRepository.flush();
            for (TenantSeed.WorkType type : seed.workTypes()) {
                workTypeByCode.put(type.code(), workTypes.createWorkType(tenantId, type.name(), type.code(),
                    type.hourlyRate(), type.costRate(), true, null));
            }
        }

        private void person(TenantSeed.Person person) {
            User user = new User();
            user.setTenant(tenant);
            user.setFirstName(person.firstName());
            user.setLastName(person.lastName());
            // People in a seed have no login of their own: a unique placeholder address and a random password.
            user.setEmail(ascii(person.firstName()) + "." + ascii(person.lastName()) + "." + randomSuffix() + "@" + tenant.getSubdomain() + ".invalid");
            user.setPassword(passwords.encode(randomSuffix() + randomSuffix()));
            user.setRole("OFFICE".equals(person.role()) ? Role.OFFICE : Role.TECHNICIAN);
            people.put(person.key(), users.save(user));
        }

        private void customer(TenantSeed.Customer seedCustomer) {
            Customer customer = new Customer();
            customer.setTenant(tenant);
            customer.setName(seedCustomer.name());
            customer.setType(CustomerType.valueOf(seedCustomer.type()));
            customer.setStatus(CustomerStatus.ACTIVE);
            customer.setBusinessId(seedCustomer.businessId());
            customer.setEmail(seedCustomer.email());
            customer.setPhone(seedCustomer.phone());
            customer.setAddress(seedCustomer.address());
            customer.setCity(seedCustomer.city());
            customer.setCreatedAt(LocalDateTime.now());
            customer.setUpdatedAt(LocalDateTime.now());
            customerByKey.put(seedCustomer.key(), customers.save(customer));
        }

        private void job(TenantSeed.Job job) {
            Customer customer = customerByKey.get(job.customer());
            Project project = new Project();
            project.setTenant(tenant);
            project.setCustomer(customer);
            project.setCode(ProjectNumbers.next(projects.findByTenantId(tenantId)));
            project.setName(job.name());
            project.setClientName(customer.getName());
            project.setStatus(ProjectStatus.valueOf(job.status()));
            project.setStartDate(day(job.startDay(), -7));
            project.setEndDate(day(job.endDay(), 21));
            project.setBudget(job.budget() == null ? BigDecimal.ZERO : job.budget());
            project.setRealizedCost(BigDecimal.ZERO);
            project.setProgressPercent(BigDecimal.valueOf(job.progress() == null ? 0 : job.progress()));
            project.setDescription(job.description());
            project.setSiteAddress(job.siteAddress() != null ? job.siteAddress() : customer.getAddress());
            project.setFieldNotes(job.fieldNotes());
            project.setCreatedAt(LocalDateTime.now());
            project.setUpdatedAt(LocalDateTime.now());
            if (job.visit() != null) {
                TenantSeed.Visit visit = job.visit();
                LocalDate date = day(visit.day(), 0);
                project.setTechnicianId(people.get(visit.technician()).getId());
                project.setScheduledStart(date.atTime(LocalTime.parse(visit.start())));
                project.setScheduledEnd(date.atTime(LocalTime.parse(visit.end())));
                project.setVisitStatus(visit.status() == null ? "SCHEDULED" : visit.status());
            }
            project.setChecklistJson(write(list(job.checklist()).stream().map(item -> new ProjectController.ChecklistItem(
                "c" + randomSuffix(), item.label(), Boolean.TRUE.equals(item.done()))).toList()));
            List<ProjectController.JobPhoto> photos = new ArrayList<>();
            for (int i = 0; i < list(job.photos()).size(); i++) {
                TenantSeed.Photo photo = job.photos().get(i);
                photos.add(new ProjectController.JobPhoto("p" + randomSuffix(), photo.kind().toLowerCase(Locale.ROOT),
                    DemoPhotos.dataUrl(photo.kind(), photo.caption(), seed.company().industry(), i),
                    day(job.startDay(), -3).atTime(9 + i, 15).toString()));
            }
            project.setPhotosJson(write(photos));
            projects.save(project);
            jobByKey.put(job.key(), project);
            if ("FIXED_PRICE".equals(job.billingMode())) {
                billing.setMode(tenantId, project.getId(), BillingMode.FIXED_PRICE, job.workSharePercent());
            }

            Map<CostType, ProjectBudgetLine> firstLine = new HashMap<>();
            for (TenantSeed.BudgetLine seedLine : list(job.budgetLines())) {
                ProjectBudgetLine line = new ProjectBudgetLine();
                line.setTenant(tenant);
                line.setProject(project);
                line.setCode(seedLine.code());
                line.setName(seedLine.name());
                line.setCostType(CostType.valueOf(seedLine.costType()));
                line.setBudgetAmount(seedLine.amount());
                line.setBudgetHours(seedLine.hours());
                line.setCreatedAt(LocalDateTime.now());
                firstLine.putIfAbsent(line.getCostType(), budgetLines.save(line));
            }

            List<Long> toApprove = new ArrayList<>();
            for (TenantSeed.Hours seedHours : list(job.hours())) {
                TimesheetEntry entry = timesheets.create(tenantId, people.get(seedHours.person()).getId(), project.getId(),
                    workTypeByCode.get(seedHours.workType()).getId(), day(seedHours.day(), 0), LocalTime.parse(seedHours.start()),
                    LocalTime.parse(seedHours.end()), BigDecimal.valueOf(seedHours.breakMinutes() == null ? 0 : seedHours.breakMinutes()),
                    seedHours.description(), firstLine.get(CostType.LABOUR));
                if (Boolean.TRUE.equals(seedHours.approved())) toApprove.add(entry.getId());
                hours++;
            }
            if (!toApprove.isEmpty()) timesheets.approve(tenantId, toApprove);

            for (TenantSeed.MaterialUse use : list(job.materials())) {
                Material material = materialBySku.get(use.sku());
                JobMaterial line = new JobMaterial();
                line.setTenant(tenant);
                line.setProject(project);
                line.setMaterial(material);
                line.setQuantity(use.quantity());
                line.setUnitPrice(material.getSalesPrice());
                line.setUnitCost(material.getPurchasePrice());
                line.setBudgetLine(firstLine.get(CostType.MATERIAL));
                jobMaterials.save(line);
            }

            for (TenantSeed.Instalment seedInstalment : list(job.instalments())) {
                ProjectInstalment instalment = billing.addInstalment(tenantId, project.getId(), seedInstalment.name(),
                    seedInstalment.amount(), day(seedInstalment.day(), 0));
                if (Boolean.TRUE.equals(seedInstalment.invoiced())) {
                    dated(invoicing.invoiceInstalment(tenantId, project.getId(), instalment.getId()), day(seedInstalment.day(), 0), "SENT");
                }
            }
            for (TenantSeed.ExtraWork seedWork : list(job.extraWorks())) {
                ExtraWork work = billing.addExtraWork(tenantId, project.getId(), owner, seedWork.title(), seedWork.description(),
                    seedWork.amount(), 100);
                if (!"PENDING".equals(seedWork.status())) {
                    billing.recordDecision(tenantId, project.getId(), work.getId(), "APPROVED".equals(seedWork.status()),
                        seedWork.decidedBy() == null ? customer.getName() : seedWork.decidedBy());
                }
            }
            if (job.invoice() != null) {
                LocalDate issued = day(job.invoice().day(), -5);
                dated(invoicing.generateFromProject(tenantId, project.getId()), issued, job.invoice().status());
            }
        }

        /** Gives a generated invoice the seed's dates and status (an invoice of a month ago is overdue). */
        private void dated(Invoice invoice, LocalDate issued, String status) {
            invoice.setIssueDate(issued);
            invoice.setDueDate(issued.plusDays(tenant.getPaymentTermDays()));
            invoice.setStatus(InvoiceStatus.valueOf(status));
            invoices.save(invoice);
            invoiceCount++;
        }

        private void quote(TenantSeed.Quote seedQuote) {
            List<QuoteCalculationService.MaterialLine> lines = list(seedQuote.lines()).stream()
                .map(use -> new QuoteCalculationService.MaterialLine(materialBySku.get(use.sku()).getId(), use.quantity()))
                .toList();
            Quote quote = quoting.createQuote(tenantId, new QuoteCalculationService.QuoteRequest(
                customerByKey.get(seedQuote.customer()).getId(), null, seedQuote.title(),
                workTypeByCode.get(seedQuote.workType()).getId(), seedQuote.laborHours(), lines, seedQuote.marginPercent()));
            if (!"DRAFT".equals(seedQuote.status())) {
                // Sent quotes have a customer link, as in the app.
                quote = portal.share(tenantId, quote.getId());
                quote.setStatus(QuoteStatus.valueOf(seedQuote.status()));
                if (!"SENT".equals(seedQuote.status())) {
                    quote.setResponseName(customerByKey.get(seedQuote.customer()).getName());
                    quote.setRespondedAt(LocalDateTime.now().minusDays(2));
                }
                quotes.save(quote);
            }
        }

        private void task(TenantSeed.Task seedTask) {
            Task task = new Task();
            task.setTenant(tenant);
            Project project = seedTask.job() == null ? null : jobByKey.get(seedTask.job());
            task.setProject(project);
            task.setCustomer(project == null ? null : project.getCustomer());
            task.setAssignee(seedTask.assignee() == null ? owner : people.get(seedTask.assignee()));
            task.setTitle(seedTask.title());
            task.setPriority(TaskPriority.valueOf(seedTask.priority()));
            task.setStatus(TaskStatus.valueOf(seedTask.status()));
            task.setDueDate(day(seedTask.dueDay(), 3));
            task.setCreatedAt(LocalDateTime.now());
            task.setUpdatedAt(LocalDateTime.now());
            tasks.save(task);
        }

        private LocalDate day(Integer offset, int fallback) {
            return today.plusDays(offset == null ? fallback : offset);
        }

        private String write(Object value) {
            try {
                return json.writeValueAsString(value);
            } catch (JsonProcessingException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private static <T> List<T> list(List<T> items) {
        return items == null ? List.of() : items;
    }

    private static String ascii(String value) {
        String plain = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "");
        return plain.isEmpty() ? "henkilo" : plain;
    }

    private static String randomSuffix() {
        return Long.toString(Math.abs(RANDOM.nextLong()) % 1_000_000_000L, 36);
    }
}
