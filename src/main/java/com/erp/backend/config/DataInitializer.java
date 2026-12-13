package com.erp.backend.config;

import com.erp.backend.entities.Product;
import com.erp.backend.entities.Customer;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.Quote;
import com.erp.backend.entities.Task;
import com.erp.backend.entities.Material;
import com.erp.backend.entities.Talo80Category;
import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.User;
import com.erp.backend.entities.WorkType;
import com.erp.backend.enums.CustomerStatus;
import com.erp.backend.enums.CustomerType;
import com.erp.backend.enums.ProjectStatus;
import com.erp.backend.enums.QuoteStatus;
import com.erp.backend.enums.Role;
import com.erp.backend.enums.TaskPriority;
import com.erp.backend.enums.TaskStatus;
import com.erp.backend.repositories.CustomerRepository;
import com.erp.backend.repositories.ProductRepository;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.QuoteRepository;
import com.erp.backend.repositories.MaterialRepository;
import com.erp.backend.repositories.Talo80CategoryRepository;
import com.erp.backend.repositories.TaskRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.repositories.UserRepository;
import com.erp.backend.entities.Invoice;
import com.erp.backend.entities.TimesheetEntry;
import com.erp.backend.enums.InvoiceStatus;
import com.erp.backend.enums.TimesheetStatus;
import com.erp.backend.repositories.InvoiceRepository;
import com.erp.backend.repositories.TimesheetEntryRepository;
import com.erp.backend.repositories.WorkTypeRepository;
import com.erp.backend.services.FinnishMoney;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Component
@Profile("!prod")
public class DataInitializer implements CommandLineRunner {

    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.repositories.ProjectBudgetLineRepository budgetLineRepository;

    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.repositories.PurchaseInvoiceRepository purchaseInvoiceRepository;

    private final TenantRepository tenantRepository;
    private final UserRepository userRepository;
    private final ProductRepository productRepository;
    private final Talo80CategoryRepository talo80CategoryRepository;
    private final CustomerRepository customerRepository;
    private final ProjectRepository projectRepository;
    private final TaskRepository taskRepository;
    private final QuoteRepository quoteRepository;
    private final MaterialRepository materialRepository;
    private final WorkTypeRepository workTypeRepository;
    private final InvoiceRepository invoiceRepository;
    private final TimesheetEntryRepository timesheetEntryRepository;
    private final PasswordEncoder passwordEncoder;

    public DataInitializer(TenantRepository tenantRepository,
                          UserRepository userRepository,
                          ProductRepository productRepository,
                          Talo80CategoryRepository talo80CategoryRepository,
                          CustomerRepository customerRepository,
                          ProjectRepository projectRepository,
                          TaskRepository taskRepository,
                          QuoteRepository quoteRepository,
                          MaterialRepository materialRepository,
                          WorkTypeRepository workTypeRepository,
                          InvoiceRepository invoiceRepository,
                          TimesheetEntryRepository timesheetEntryRepository,
                          PasswordEncoder passwordEncoder) {
        this.tenantRepository = tenantRepository;
        this.userRepository = userRepository;
        this.productRepository = productRepository;
        this.talo80CategoryRepository = talo80CategoryRepository;
        this.customerRepository = customerRepository;
        this.projectRepository = projectRepository;
        this.taskRepository = taskRepository;
        this.quoteRepository = quoteRepository;
        this.materialRepository = materialRepository;
        this.workTypeRepository = workTypeRepository;
        this.invoiceRepository = invoiceRepository;
        this.timesheetEntryRepository = timesheetEntryRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(String... args) {
        Tenant tenant = tenantRepository.findBySubdomain("demo").orElseGet(() -> {
            Tenant newTenant = new Tenant();
            newTenant.setName(com.erp.backend.services.FinnishMoney.SELLER_NAME);
            newTenant.setSubdomain("demo");
            newTenant.setCreatedAt(java.time.Instant.now());
            newTenant.setBusinessId(com.erp.backend.services.FinnishMoney.SELLER_BUSINESS_ID);
            newTenant.setStreetAddress("Käenkuja 4");
            newTenant.setPostalCode("00500");
            newTenant.setCity("Helsinki");
            newTenant.setEmail("toimisto@nordicservice.fi");
            newTenant.setPhone("010 324 2200");
            // Passes the IBAN checksum but is not a real account; the UI labels it as a demo account.
            newTenant.setIban(com.erp.backend.services.FinnishMoney.DEMO_IBAN);
            return tenantRepository.save(newTenant);
        });

        if (userRepository.findByEmail("admin@demo.local").isPresent()) {
            User admin = userRepository.findByEmail("admin@demo.local").orElseThrow();
            User fieldWorker = userRepository.findByEmail("field@demo.local").orElseThrow();
            seedTechnicians(tenant);
            seedDemoRecords(tenant, admin, fieldWorker);
            return;
        }

        User admin = new User();
        admin.setTenant(tenant);
        admin.setFirstName("Emilia");
        admin.setLastName("Laine");
        admin.setEmail("admin@demo.local");
        admin.setPassword(passwordEncoder.encode("admin123"));
        admin.setRole(Role.OWNER);
        userRepository.save(admin);

        User fieldWorker = new User();
        fieldWorker.setTenant(tenant);
        fieldWorker.setFirstName("Mika");
        fieldWorker.setLastName("Korhonen");
        fieldWorker.setEmail("field@demo.local");
        fieldWorker.setPassword(passwordEncoder.encode("field123"));
        fieldWorker.setRole(Role.TECHNICIAN);
        userRepository.save(fieldWorker);
        seedTechnicians(tenant);

        Talo80Category insulation = new Talo80Category();
        insulation.setTenant(tenant);
        insulation.setCode("01");
        insulation.setTitle("Eristys");
        insulation.setDescription("Lämpö- ja äänieristeet");
        insulation = talo80CategoryRepository.save(insulation);

        Talo80Category wallPanels = new Talo80Category();
        wallPanels.setTenant(tenant);
        wallPanels.setCode("0101");
        wallPanels.setTitle("Seinäpaneelit");
        wallPanels.setDescription("Seinäpaneelijärjestelmät");
        wallPanels.setParent(insulation);
        talo80CategoryRepository.save(wallPanels);

        Product product1 = new Product();
        product1.setTenant(tenant);
        product1.setCode("A-100");
        product1.setName("Seinäpaneeli 1200x3000");
        product1.setTalo80Category(insulation.getCode());
        product1.setCategory(insulation);
        product1.setUnitCost(new BigDecimal("11.50"));
        product1.setUnitPrice(new BigDecimal("18.90"));
        product1.setWholesalerName("Tuotela");
        productRepository.save(product1);

        Product product2 = new Product();
        product2.setTenant(tenant);
        product2.setCode("A-200");
        product2.setName("Kattovilla 150 mm");
        product2.setTalo80Category(insulation.getCode());
        product2.setCategory(insulation);
        product2.setUnitCost(new BigDecimal("13.20"));
        product2.setUnitPrice(new BigDecimal("21.50"));
        product2.setWholesalerName("Tuotela");
        productRepository.save(product2);

        if (workTypeRepository.findByTenantId(tenant.getId()).isEmpty()) {
            workTypeRepository.saveAll(java.util.List.of(
                workType(tenant, "Asennustyö", "AS-01", new BigDecimal("58.50"), new BigDecimal("36.00"), true, "Työmaa-asennukset ja rakennusvarusteet"),
                workType(tenant, "Kunnossapito", "KA-01", new BigDecimal("52.00"), new BigDecimal("32.00"), true, "Käynti- ja huoltotyöt"),
                workType(tenant, "Suunnittelu", "SU-01", new BigDecimal("75.00"), new BigDecimal("45.00"), true, "Suunnittelutyö ja koordinaatio")
            ));
        }

        seedDemoRecords(tenant, admin, fieldWorker);
    }

    private void seedTechnicians(Tenant tenant) {
        ensureField(tenant, "Aino", "Virtanen", "aino@demo.local");
        ensureField(tenant, "Leo", "Nieminen", "leo@demo.local");
        ensureField(tenant, "Sara", "Leppänen", "sara@demo.local");
    }

    private void ensureField(Tenant tenant, String first, String last, String email) {
        if (userRepository.findByEmail(email).isPresent()) return;
        User user = new User();
        user.setTenant(tenant);
        user.setFirstName(first);
        user.setLastName(last);
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode("field123"));
        user.setRole(Role.TECHNICIAN);
        userRepository.save(user);
    }

    private void schedule(Project project, Long technicianId, LocalDateTime start, LocalDateTime end, String visitStatus) {
        project.setTechnicianId(technicianId);
        project.setScheduledStart(start);
        project.setScheduledEnd(end);
        project.setVisitStatus(visitStatus);
    }

    private WorkType workType(Tenant tenant, String name, String code, BigDecimal hourlyRate, BigDecimal costRate, boolean billable, String description) {
        WorkType workType = new WorkType();
        workType.setTenant(tenant);
        workType.setName(name);
        workType.setCode(code);
        workType.setHourlyRate(hourlyRate);
        workType.setCostRate(costRate);
        workType.setBillable(billable);
        workType.setDescription(description);
        return workType;
    }

    private void seedDemoRecords(Tenant tenant, User admin, User fieldWorker) {
        if (!customerRepository.findByTenantId(tenant.getId()).isEmpty()) {
            return;
        }

        Customer kallio = customer(tenant, "Kallio & Co.", CustomerType.COMPANY, "Helsinki", "hello@kallio.example", "2617416-4", "Agricolankatu 12, 00530 Helsinki", "09 4241 110");
        Customer corner = customer(tenant, "Pohjoinen Kulma Oy", CustomerType.COMPANY, "Helsinki", "huolto@pohjoinenkulma.example", "1948372-7", "Pasilanraitio 5, 00240 Helsinki", "040 552 1180");
        Customer mira = customer(tenant, "Mira Salonen", CustomerType.PRIVATE, "Espoo", "mira@example.com", null, "Suvelantie 8, 02760 Espoo", "050 551 5474");
        Customer properties = customer(tenant, "Helsingin Kiinteistöt Oy", CustomerType.COMPANY, "Helsinki", "projects@helsinginkiinteistot.example", "0832145-8", "Punavuorenkatu 2, 00120 Helsinki", "09 681 220");
        customerRepository.saveAll(java.util.List.of(kallio, corner, mira, properties));

        Project heatPump = project(tenant, kallio, "TY-2408", "Ilmalämpöpumpun asennus", ProjectStatus.ACTIVE, new BigDecimal("17570.00"), new BigDecimal("72"), "Agricolankatu 12, 00530 Helsinki");
        Project electric = project(tenant, corner, "TY-2411", "Sähkötöiden vikakorjaus", ProjectStatus.PLANNING, new BigDecimal("4388.50"), new BigDecimal("34"), "Pasilanraitio 5, 00240 Helsinki");
        Project terrace = project(tenant, mira, "TY-2397", "Terassin vesieristys", ProjectStatus.ACTIVE, new BigDecimal("2748.45"), new BigDecimal("58"), "Suvelantie 8, 02760 Espoo");
        Project office = project(tenant, properties, "TY-2389", "Toimistokiinteistön huolto", ProjectStatus.COMPLETED, new BigDecimal("3249.50"), new BigDecimal("100"), "Punavuorenkatu 2, 00120 Helsinki");
        projectRepository.saveAll(java.util.List.of(heatPump, electric, terrace, office));
        User aino = userRepository.findByEmail("aino@demo.local").orElseThrow();
        User leo = userRepository.findByEmail("leo@demo.local").orElseThrow();
        schedule(heatPump, fieldWorker.getId(), LocalDate.now().atTime(8, 0), LocalDate.now().atTime(11, 30), "SCHEDULED");
        schedule(terrace, aino.getId(), LocalDate.now().atTime(13, 0), LocalDate.now().atTime(16, 0), "SCHEDULED");
        schedule(office, leo.getId(), LocalDate.now().minusDays(1).atTime(8, 0), LocalDate.now().minusDays(1).atTime(11, 0), "DONE");
        projectRepository.saveAll(java.util.List.of(heatPump, electric, terrace, office));

        taskRepository.saveAll(java.util.List.of(
            task(tenant, heatPump, kallio, fieldWorker, "Vahvista materiaalitoimitus", TaskPriority.HIGH, TaskStatus.IN_PROGRESS, LocalDate.now()),
            task(tenant, heatPump, kallio, admin, "Lähetä Kallion päivitetty tarjous", TaskPriority.URGENT, TaskStatus.NOT_STARTED, LocalDate.now()),
            task(tenant, terrace, mira, fieldWorker, "Lisää työmaakuvat", TaskPriority.NORMAL, TaskStatus.NOT_STARTED, LocalDate.now().plusDays(1)),
            task(tenant, office, properties, admin, "Hyväksy viikon tunnit", TaskPriority.NORMAL, TaskStatus.COMPLETED, LocalDate.now().plusDays(2))
        ));

        com.erp.backend.entities.Quote kallioQuote = quote(tenant, kallio, "TAR-2408", "Ilmalämpöpumpun asennus", new BigDecimal("8200"), new BigDecimal("6460"), QuoteStatus.SENT, null);
        kallioQuote.setShareToken("demo-kallio");
        quoteRepository.saveAll(java.util.List.of(
            kallioQuote,
            quote(tenant, corner, "TAR-2411", "Sähkötöiden vikakorjaus", new BigDecimal("2400"), new BigDecimal("1100"), QuoteStatus.DRAFT, null),
            quote(tenant, mira, "TAR-2397", "Terassin vesieristys", new BigDecimal("1680"), new BigDecimal("510"), QuoteStatus.ACCEPTED, terrace),
            quote(tenant, properties, "TAR-2389", "Toimistokiinteistön huolto", new BigDecimal("2100"), new BigDecimal("490"), QuoteStatus.ACCEPTED, office)
        ));

        materialRepository.saveAll(java.util.List.of(
            material(tenant, "Lämpöpumpun suodatinsarja", "MAT-102", "LVI", "18.90", "32.50", "24", "8"),
            material(tenant, "Sähkökaluste, matta musta", "MAT-087", "Sähkö", "42.00", "69.00", "18", "6"),
            material(tenant, "Vedeneristysmatto", "MAT-064", "Rakennus", "28.50", "49.90", "40", "10"),
            material(tenant, "Lattialämmityksen termostaatti", "MAT-031", "LVI", "51.00", "89.00", "6", "4")
        ));

        if (timesheetEntryRepository.findByProjectAndTenant(terrace.getId(), tenant.getId()).isEmpty()) {
            WorkType installation = workTypeRepository.findByTenantId(tenant.getId()).get(0);
            TimesheetEntry entry = new TimesheetEntry();
            entry.setTenant(tenant);
            entry.setUser(fieldWorker);
            entry.setProject(terrace);
            entry.setWorkType(installation);
            entry.setWorkDate(LocalDate.now().minusDays(1));
            entry.setStartTime(java.time.LocalTime.of(8, 0));
            entry.setEndTime(java.time.LocalTime.of(15, 0));
            entry.setBreakMinutes(new BigDecimal("30"));
            entry.setTotalHours(new BigDecimal("6.50"));
            entry.setDescription("Ulkoyksikön asennus");
            entry.setStatus(TimesheetStatus.SUBMITTED);
            entry.setBudgetLine(seedBudget(tenant, terrace));
            timesheetEntryRepository.save(entry);
        }

        if (invoiceRepository.findByTenantId(tenant.getId()).isEmpty()) {
            invoiceRepository.save(seedInvoice(tenant, heatPump, kallio, new BigDecimal("4200"), new BigDecimal("1860"), InvoiceStatus.SENT, "L-1048"));
            invoiceRepository.save(seedInvoice(tenant, terrace, mira, new BigDecimal("1680"), new BigDecimal("399.20"), InvoiceStatus.PAID, "L-1046"));
        }
    }

    /** A cost budget for the terrace job; returns its labour line. */
    private com.erp.backend.entities.ProjectBudgetLine seedBudget(Tenant tenant, Project project) {
        com.erp.backend.entities.ProjectBudgetLine labour = budgetLine(tenant, project, "1610", "Vedeneristystyö",
            com.erp.backend.enums.CostType.LABOUR, "900.00", "20");
        com.erp.backend.entities.ProjectBudgetLine materials = budgetLineRepository.save(budgetLine(tenant, project, "1620",
            "Vedeneristysmateriaalit", com.erp.backend.enums.CostType.MATERIAL, "400.00", null));
        // One supplier invoice already booked to the job, one still waiting to be split.
        com.erp.backend.entities.PurchaseInvoice primer = purchaseInvoice(tenant, "Rakennustarvike Oy", "RT-88412",
            "142.40", "36.31", false, 6, "Pohjuste ja saumanauha");
        com.erp.backend.entities.PurchaseAllocation booked = new com.erp.backend.entities.PurchaseAllocation();
        booked.setTenant(tenant);
        booked.setPurchaseInvoice(primer);
        booked.setProject(project);
        booked.setBudgetLine(materials);
        booked.setAmount(new BigDecimal("142.40"));
        primer.getAllocations().add(booked);
        purchaseInvoiceRepository.save(primer);
        purchaseInvoiceRepository.save(purchaseInvoice(tenant, "Pinnoitus Laine Oy", "PL-2026-118",
            "480.00", "0.00", true, 2, "Terassin pinnoitus, aliurakka"));
        budgetLineRepository.save(budgetLine(tenant, project, "1690", "Työmaan yleiskulut",
            com.erp.backend.enums.CostType.OTHER, "120.00", null));
        return budgetLineRepository.save(labour);
    }

    private com.erp.backend.entities.ProjectBudgetLine budgetLine(Tenant tenant, Project project, String code, String name,
                                                                  com.erp.backend.enums.CostType type, String amount, String hours) {
        com.erp.backend.entities.ProjectBudgetLine line = new com.erp.backend.entities.ProjectBudgetLine();
        line.setTenant(tenant);
        line.setProject(project);
        line.setCode(code);
        line.setName(name);
        line.setCostType(type);
        line.setBudgetAmount(new BigDecimal(amount));
        line.setBudgetHours(hours == null ? null : new BigDecimal(hours));
        line.setCreatedAt(java.time.LocalDateTime.now());
        return line;
    }

    private com.erp.backend.entities.PurchaseInvoice purchaseInvoice(Tenant tenant, String supplier, String number, String net,
                                                                     String vat, boolean reverseCharge, int daysAgo, String description) {
        com.erp.backend.entities.PurchaseInvoice invoice = new com.erp.backend.entities.PurchaseInvoice();
        invoice.setTenant(tenant);
        invoice.setSupplierName(supplier);
        invoice.setSupplierKey(supplier.toLowerCase(java.util.Locale.ROOT));
        invoice.setInvoiceNumber(number);
        invoice.setInvoiceDate(LocalDate.now().minusDays(daysAgo));
        invoice.setDueDate(LocalDate.now().minusDays(daysAgo).plusDays(14));
        invoice.setNetAmount(new BigDecimal(net));
        invoice.setVatAmount(new BigDecimal(vat));
        invoice.setReverseCharge(reverseCharge);
        invoice.setDescription(description);
        invoice.setCreatedAt(java.time.LocalDateTime.now());
        return invoice;
    }

    private Invoice seedInvoice(Tenant tenant, Project project, Customer customer, BigDecimal labour, BigDecimal material, InvoiceStatus status, String number) {
        BigDecimal subtotal = labour.add(material);
        BigDecimal vat = FinnishMoney.money(subtotal.multiply(FinnishMoney.VAT_RATE));
        Invoice invoice = new Invoice();
        invoice.setTenant(tenant);
        invoice.setProject(project);
        invoice.setCustomer(customer);
        invoice.setNumber(number);
        invoice.setReferenceNumber(FinnishMoney.referenceNumber(number));
        invoice.setStatus(status);
        invoice.setIssueDate(LocalDate.now().minusDays(3));
        invoice.setDueDate(status == InvoiceStatus.PAID ? LocalDate.now().plusDays(4) : LocalDate.now().plusDays(11));
        invoice.setPaymentTerms(FinnishMoney.PAYMENT_TERMS);
        invoice.setLabourNet(labour);
        invoice.setMaterialNet(material);
        invoice.setSubtotal(subtotal);
        invoice.setVat(vat);
        invoice.setTotal(FinnishMoney.money(subtotal.add(vat)));
        invoice.setHouseholdCredit(customer.getType() == CustomerType.PRIVATE ? FinnishMoney.householdCredit(labour) : BigDecimal.ZERO.setScale(2));
        invoice.setSellerName(tenant.getName());
        invoice.setSellerBusinessId(tenant.getBusinessId());
        invoice.setSellerAddress(tenant.postalAddress());
        invoice.setSellerEmail(tenant.getEmail());
        invoice.setSellerPhone(tenant.getPhone());
        invoice.setSellerIban(tenant.getIban());
        return invoice;
    }

    private Customer customer(Tenant tenant, String name, CustomerType type, String city, String email, String businessId, String address, String phone) {
        Customer customer = new Customer();
        customer.setTenant(tenant);
        customer.setName(name);
        customer.setType(type);
        customer.setStatus(CustomerStatus.ACTIVE);
        customer.setCity(city);
        customer.setEmail(email);
        customer.setBusinessId(businessId);
        customer.setAddress(address);
        customer.setPhone(phone);
        return customer;
    }

    private Project project(Tenant tenant, Customer customer, String code, String name, ProjectStatus status, BigDecimal budget, BigDecimal progress, String siteAddress) {
        Project project = new Project();
        project.setTenant(tenant);
        project.setCustomer(customer);
        project.setCode(code);
        project.setName(name);
        project.setClientName(customer.getName());
        project.setStatus(status);
        project.setStartDate(LocalDate.now().minusDays(20));
        project.setEndDate(LocalDate.now().plusDays(30));
        project.setBudget(budget);
        project.setRealizedCost(BigDecimal.ZERO);
        project.setProgressPercent(progress);
        project.setSiteAddress(siteAddress);
        return project;
    }

    private Task task(Tenant tenant, Project project, Customer customer, User assignee, String title, TaskPriority priority, TaskStatus status, LocalDate dueDate) {
        Task task = new Task();
        task.setTenant(tenant);
        task.setProject(project);
        task.setCustomer(customer);
        task.setAssignee(assignee);
        task.setTitle(title);
        task.setPriority(priority);
        task.setStatus(status);
        task.setDueDate(dueDate);
        task.setEstimatedHours(new BigDecimal("2.0"));
        return task;
    }

    private Quote quote(Tenant tenant, Customer customer, String number, String title, BigDecimal labour, BigDecimal material, QuoteStatus status, Project project) {
        BigDecimal subtotal = labour.add(material);
        BigDecimal vat = com.erp.backend.services.FinnishMoney.money(subtotal.multiply(com.erp.backend.services.FinnishMoney.VAT_RATE));
        Quote quote = new Quote();
        quote.setTenant(tenant);
        quote.setCustomer(customer);
        quote.setQuoteNumber(number);
        quote.setTitle(title);
        quote.setLabourAmount(labour);
        quote.setMaterialAmount(material);
        quote.setSubtotal(subtotal);
        quote.setVat(vat);
        quote.setTotalAmount(com.erp.backend.services.FinnishMoney.money(subtotal.add(vat)));
        quote.setTargetMargin(BigDecimal.ZERO);
        quote.setMarginPercent(BigDecimal.ZERO);
        quote.setStatus(status);
        quote.setValidityDate(LocalDate.now().plusDays(30));
        quote.setPaymentTerms(com.erp.backend.services.FinnishMoney.PAYMENT_TERMS);
        quote.setConvertedProjectId(project == null ? null : project.getId());
        return quote;
    }

    private Material material(Tenant tenant, String name, String sku, String category,
                              String purchasePrice, String salesPrice, String stockQuantity, String reorderPoint) {
        Material material = new Material();
        material.setTenant(tenant);
        material.setName(name);
        material.setSku(sku);
        material.setCategory(category);
        material.setSupplier("Tuotela");
        material.setPurchasePrice(new BigDecimal(purchasePrice));
        material.setSalesPrice(new BigDecimal(salesPrice));
        material.setVat(new BigDecimal("25.50"));
        material.setStockQuantity(new BigDecimal(stockQuantity));
        material.setReorderPoint(new BigDecimal(reorderPoint));
        return material;
    }
}
