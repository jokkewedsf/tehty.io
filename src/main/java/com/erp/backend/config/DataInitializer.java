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
import com.erp.backend.repositories.WorkTypeRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;

@Component
public class DataInitializer implements CommandLineRunner {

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
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(String... args) {
        Tenant tenant = tenantRepository.findBySubdomain("demo").orElseGet(() -> {
            Tenant newTenant = new Tenant();
            newTenant.setName("Rakennus Oy Demo");
            newTenant.setSubdomain("demo");
            return tenantRepository.save(newTenant);
        });

        if (userRepository.findByEmail("admin@demo.local").isPresent()) {
            User admin = userRepository.findByEmail("admin@demo.local").orElseThrow();
            User fieldWorker = userRepository.findByEmail("field@demo.local").orElseThrow();
            seedDemoRecords(tenant, admin, fieldWorker);
            return;
        }

        User admin = new User();
        admin.setTenant(tenant);
        admin.setFirstName("Pää");
        admin.setLastName("Käyttäjä");
        admin.setEmail("admin@demo.local");
        admin.setPassword(passwordEncoder.encode("admin123"));
        admin.setRole(Role.ADMIN);
        userRepository.save(admin);

        User fieldWorker = new User();
        fieldWorker.setTenant(tenant);
        fieldWorker.setFirstName("Kenttä");
        fieldWorker.setLastName("Työmies");
        fieldWorker.setEmail("field@demo.local");
        fieldWorker.setPassword(passwordEncoder.encode("field123"));
        fieldWorker.setRole(Role.FIELD_WORKER);
        userRepository.save(fieldWorker);

        Talo80Category insulation = new Talo80Category();
        insulation.setTenant(tenant);
        insulation.setCode("01");
        insulation.setTitle("Insulation");
        insulation.setDescription("Thermal and acoustic insulation materials");
        insulation = talo80CategoryRepository.save(insulation);

        Talo80Category wallPanels = new Talo80Category();
        wallPanels.setTenant(tenant);
        wallPanels.setCode("0101");
        wallPanels.setTitle("Wall Panels");
        wallPanels.setDescription("Wall panel systems");
        wallPanels.setParent(insulation);
        talo80CategoryRepository.save(wallPanels);

        Product product1 = new Product();
        product1.setTenant(tenant);
        product1.setCode("A-100");
        product1.setName("Wall Panel 1200x3000");
        product1.setTalo80Category(insulation.getCode());
        product1.setCategory(insulation);
        product1.setUnitCost(new BigDecimal("11.50"));
        product1.setUnitPrice(new BigDecimal("18.90"));
        product1.setWholesalerName("Tuotela");
        productRepository.save(product1);

        Product product2 = new Product();
        product2.setTenant(tenant);
        product2.setCode("A-200");
        product2.setName("Roof Insulation 150 mm");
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

        Customer kallio = customer(tenant, "Kallio & Co.", CustomerType.COMPANY, "Helsinki", "hello@kallio.example");
        Customer northline = customer(tenant, "Northline Studios", CustomerType.COMPANY, "Helsinki", "studio@northline.example");
        Customer mira = customer(tenant, "Mira Salonen", CustomerType.PRIVATE, "Espoo", "mira@example.com");
        Customer helsinkiProperties = customer(tenant, "Helsinki Properties", CustomerType.COMPANY, "Helsinki", "projects@helsinkiproperties.example");
        customerRepository.saveAll(java.util.List.of(kallio, northline, mira, helsinkiProperties));

        Project renovation = project(tenant, kallio, "Kallio residence renovation", ProjectStatus.ACTIVE, new BigDecimal("128000"), new BigDecimal("82000"), new BigDecimal("72"));
        Project office = project(tenant, northline, "Lauttasaari office fit-out", ProjectStatus.PLANNING, new BigDecimal("245000"), new BigDecimal("36000"), new BigDecimal("34"));
        Project terrace = project(tenant, mira, "Harju terrace rebuild", ProjectStatus.ACTIVE, new BigDecimal("74000"), new BigDecimal("44000"), new BigDecimal("58"));
        Project hvac = project(tenant, helsinkiProperties, "Hietalahti HVAC upgrade", ProjectStatus.COMPLETED, new BigDecimal("96000"), new BigDecimal("91000"), new BigDecimal("100"));
        projectRepository.saveAll(java.util.List.of(renovation, office, terrace, hvac));

        taskRepository.saveAll(java.util.List.of(
            task(tenant, renovation, kallio, fieldWorker, "Confirm tile delivery window", TaskPriority.HIGH, TaskStatus.IN_PROGRESS, LocalDate.now()),
            task(tenant, office, northline, admin, "Send revised office quote", TaskPriority.URGENT, TaskStatus.NOT_STARTED, LocalDate.now()),
            task(tenant, terrace, mira, fieldWorker, "Upload site progress photos", TaskPriority.NORMAL, TaskStatus.NOT_STARTED, LocalDate.now().plusDays(1)),
            task(tenant, renovation, kallio, admin, "Approve hours for week 41", TaskPriority.NORMAL, TaskStatus.COMPLETED, LocalDate.now().plusDays(2))
        ));

        quoteRepository.saveAll(java.util.List.of(
            quote(tenant, kallio, "Q-1048", "Kallio residence renovation", new BigDecimal("128000"), QuoteStatus.SENT),
            quote(tenant, northline, "Q-1047", "Lauttasaari office fit-out", new BigDecimal("245000"), QuoteStatus.DRAFT),
            quote(tenant, mira, "Q-1046", "Harju terrace rebuild", new BigDecimal("74000"), QuoteStatus.ACCEPTED),
            quote(tenant, helsinkiProperties, "Q-1045", "Hietalahti HVAC upgrade", new BigDecimal("96000"), QuoteStatus.ACCEPTED)
        ));

        materialRepository.saveAll(java.util.List.of(
            material(tenant, "White oak flooring", "MAT-102", "Flooring", "18.90", "32.50", "240", "50"),
            material(tenant, "Matte black fixtures", "MAT-087", "Fixtures", "42.00", "69.00", "18", "20"),
            material(tenant, "Acoustic wall panels", "MAT-064", "Wall panels", "28.50", "49.90", "84", "25")
        ));
    }

    private Customer customer(Tenant tenant, String name, CustomerType type, String city, String email) {
        Customer customer = new Customer();
        customer.setTenant(tenant);
        customer.setName(name);
        customer.setType(type);
        customer.setStatus(CustomerStatus.ACTIVE);
        customer.setCity(city);
        customer.setEmail(email);
        return customer;
    }

    private Project project(Tenant tenant, Customer customer, String name, ProjectStatus status, BigDecimal budget, BigDecimal realizedCost, BigDecimal progress) {
        Project project = new Project();
        project.setTenant(tenant);
        project.setCustomer(customer);
        project.setName(name);
        project.setClientName(customer.getName());
        project.setStatus(status);
        project.setStartDate(LocalDate.now().minusDays(45));
        project.setEndDate(LocalDate.now().plusDays(90));
        project.setBudget(budget);
        project.setRealizedCost(realizedCost);
        project.setProgressPercent(progress);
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

    private Quote quote(Tenant tenant, Customer customer, String number, String title, BigDecimal subtotal, QuoteStatus status) {
        Quote quote = new Quote();
        quote.setTenant(tenant);
        quote.setCustomer(customer);
        quote.setQuoteNumber(number);
        quote.setTitle(title);
        quote.setSubtotal(subtotal);
        quote.setVat(subtotal.multiply(new BigDecimal("0.24")));
        quote.setTotalAmount(subtotal.multiply(new BigDecimal("1.24")));
        quote.setTargetMargin(new BigDecimal("0.30"));
        quote.setMarginPercent(new BigDecimal("30"));
        quote.setStatus(status);
        quote.setValidityDate(LocalDate.now().plusDays(30));
        return quote;
    }

    private Material material(Tenant tenant, String name, String sku, String category,
                              String purchasePrice, String salesPrice, String stockQuantity, String reorderPoint) {
        Material material = new Material();
        material.setTenant(tenant);
        material.setName(name);
        material.setSku(sku);
        material.setCategory(category);
        material.setSupplier("Default supplier");
        material.setPurchasePrice(new BigDecimal(purchasePrice));
        material.setSalesPrice(new BigDecimal(salesPrice));
        material.setVat(new BigDecimal("24"));
        material.setStockQuantity(new BigDecimal(stockQuantity));
        material.setReorderPoint(new BigDecimal(reorderPoint));
        return material;
    }
}
