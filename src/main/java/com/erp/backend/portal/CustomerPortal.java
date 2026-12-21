package com.erp.backend.portal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.controllers.CompanyController;
import com.erp.backend.controllers.InvoiceController;
import com.erp.backend.email.EmailOutbox;
import com.erp.backend.entities.Customer;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.Quote;
import com.erp.backend.entities.Tenant;
import com.erp.backend.enums.InvoiceStatus;
import com.erp.backend.enums.QuoteStatus;
import com.erp.backend.push.PushService;
import com.erp.backend.repositories.CustomerRepository;
import com.erp.backend.repositories.InvoiceRepository;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.QuoteRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.services.CustomerService;
import com.erp.backend.services.QuoteCalculationService;
import com.erp.backend.tenancy.TenantAddresses;

/**
 * Asiakasportaali and the website request form (Jobber's Client Hub and online requests, Finnish
 * style). Public, under /api/portal/: the form a company puts on its website, a sign-in link sent to
 * a customer's e-mail, and the portal itself — open quotes, coming visits, invoices with the bank
 * reference, the job history, and a new request. A request becomes a quote request (Tarjouspyyntö)
 * and the office is told.
 */
@RestController
@RequestMapping("/api/portal")
public class CustomerPortal {

    static final Duration LINK_LIFETIME = Duration.ofDays(90);
    private static final SecureRandom RANDOM = new SecureRandom();

    public record FormView(String companyName, String logoDataUrl, String phone, String email, String intro, List<String> services, String thanks) {
    }

    /** {@code website} is a hidden field people leave empty; bots fill it. */
    public record RequestInput(String name, String email, String phone, String address, String postalCode, String city, String service,
                               String description, LocalDate preferredDate, String website) {
    }

    public record Sent(boolean ok, String message) {
    }

    public record LoginInput(String formKey, String email) {
    }

    public record QuoteRow(String number, String title, String status, java.math.BigDecimal total, LocalDate validUntil, String shareToken) {
    }

    public record VisitRow(String code, String name, LocalDateTime start, LocalDateTime end, String address, String status) {
    }

    public record JobRow(String code, String name, String status, LocalDate startDate, LocalDate endDate) {
    }

    public record Hub(CompanyController.CompanyResponse company, String customerName, String address, List<QuoteRow> quotes, List<VisitRow> visits,
                      List<JobRow> jobs, List<InvoiceController.InvoiceSummary> invoices, List<String> services) {
    }

    public record NewRequest(String service, String description, LocalDate preferredDate, String address) {
    }

    private final RequestFormRepository forms;
    private final PortalLinkRepository links;
    private final TenantRepository tenants;
    private final CustomerRepository customers;
    private final CustomerService customerService;
    private final QuoteCalculationService quotesService;
    private final QuoteRepository quotes;
    private final ProjectRepository projects;
    private final InvoiceRepository invoices;
    private final EmailOutbox emails;
    private final PushService push;
    private final TenantAddresses addresses;

    public CustomerPortal(RequestFormRepository forms, PortalLinkRepository links, TenantRepository tenants, CustomerRepository customers,
                          CustomerService customerService, QuoteCalculationService quotesService, QuoteRepository quotes, ProjectRepository projects,
                          InvoiceRepository invoices, EmailOutbox emails, PushService push, TenantAddresses addresses) {
        this.forms = forms;
        this.links = links;
        this.tenants = tenants;
        this.customers = customers;
        this.customerService = customerService;
        this.quotesService = quotesService;
        this.quotes = quotes;
        this.projects = projects;
        this.invoices = invoices;
        this.emails = emails;
        this.push = push;
        this.addresses = addresses;
    }

    // ---- the website request form ----

    @GetMapping("/form/{key}")
    @Transactional(readOnly = true)
    public FormView form(@PathVariable String key) {
        PortalRows.Form form = openForm(key);
        Tenant tenant = tenant(form.getTenantId());
        return new FormView(tenant.getName(), CompanyController.CompanyResponse.from(tenant).logoDataUrl(), tenant.getPhone(), tenant.getEmail(),
            form.getIntro(), services(form), form.getThanks());
    }

    @PostMapping("/form/{key}")
    @Transactional
    public Sent request(@PathVariable String key, @RequestBody RequestInput input) {
        PortalRows.Form form = openForm(key);
        // A bot fills the hidden field: say thanks and do nothing.
        if (input.website() != null && !input.website().isBlank()) return new Sent(true, thanks(form));
        String name = text(input.name(), 120);
        String email = text(input.email(), 200);
        String phone = text(input.phone(), 40);
        String description = text(input.description(), 2000);
        if (name == null) throw bad("Kirjoita nimesi.");
        if (email == null && phone == null) throw bad("Anna sähköposti tai puhelinnumero, jotta voimme vastata.");
        if (email != null && !email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) throw bad("Tarkista sähköpostiosoite.");
        if (phone != null && !phone.matches("[+0-9 ()-]{5,40}")) throw bad("Tarkista puhelinnumero.");
        if (description == null) throw bad("Kerro lyhyesti, mitä tarvitset.");
        String service = text(input.service(), 120);
        if (service != null && !services(form).isEmpty() && !services(form).contains(service)) service = null;
        Long tenantId = form.getTenantId();
        Customer customer = findOrCreateCustomer(tenantId, name, email, phone, input.address(), input.postalCode(), input.city());
        String address = joinAddress(input.address(), input.postalCode(), input.city());
        Quote quote = createRequest(tenantId, customer, service, description, input.preferredDate(), address,
            List.of(name, phone == null ? "" : phone, email == null ? "" : email), "Kotisivun lomake");
        if (email != null) {
            emails.queue(tenantId, "form-thanks-" + quote.getId(), email, "Kiitos yhteydenotosta – " + tenant(tenantId).getName(),
                "Hei " + name + ",\n\n" + thanks(form) + "\n\nPyyntösi: " + (service == null ? "" : service + " – ") + description
                    + "\n\nYstävällisin terveisin\n" + tenant(tenantId).getName());
        }
        return new Sent(true, thanks(form));
    }

    // ---- sign-in to the portal ----

    /** Sends a sign-in link to a customer's e-mail. Always the same answer, so nobody learns who is a customer. */
    @PostMapping("/customer/login")
    @Transactional
    public Sent login(@RequestBody LoginInput input) {
        String email = text(input.email(), 200);
        String answer = "Jos osoite löytyy asiakasrekisteristä, lähetimme siihen kirjautumislinkin. Linkki on voimassa 90 päivää.";
        if (email == null || input.formKey() == null) return new Sent(true, answer);
        var form = forms.findByFormKey(input.formKey()).filter(PortalRows.Form::isEnabled).orElse(null);
        if (form == null) return new Sent(true, answer);
        customers.findByTenantId(form.getTenantId()).stream()
            .filter((c) -> email.equalsIgnoreCase(c.getEmail()) || email.equalsIgnoreCase(c.getInvoiceEmail()))
            .findFirst()
            .ifPresent((c) -> sendLink(c, email));
        return new Sent(true, answer);
    }

    /** A new sign-in link for the customer, e-mailed when {@code to} is given; returns the link. */
    public String createLink(Customer customer, String to) {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        PortalRows.Link link = new PortalRows.Link();
        link.setTenantId(customer.getTenant().getId());
        link.setCustomerId(customer.getId());
        link.setTokenHash(hash(token));
        link.setExpiresAt(Instant.now().plus(LINK_LIFETIME));
        links.save(link);
        String url = addresses.linkBase(customer.getTenant()) + "/asiakas/?t=" + token;
        if (to != null) {
            emails.queue(customer.getTenant().getId(), "portal-" + link.getId(), to, "Asiakasportaali – " + customer.getTenant().getName(),
                "Hei,\n\ntästä linkistä näet tarjouksesi, tulevat käynnit, laskut ja työhistorian sekä voit pyytää uutta työtä:\n\n" + url
                    + "\n\nLinkki on henkilökohtainen ja voimassa 90 päivää.\n\nYstävällisin terveisin\n" + customer.getTenant().getName());
        }
        return url;
    }

    private void sendLink(Customer customer, String to) {
        createLink(customer, to);
    }

    // ---- the portal ----

    @GetMapping("/customer/{token}")
    @Transactional
    public Hub hub(@PathVariable String token) {
        PortalRows.Link link = openLink(token);
        Customer customer = customers.findByIdAndTenantId(link.getCustomerId(), link.getTenantId()).orElseThrow(this::expired);
        Long tenantId = link.getTenantId();
        Long cid = customer.getId();
        List<Quote> own = quotes.findByTenantId(tenantId).stream().filter((q) -> q.getCustomer() != null && cid.equals(q.getCustomer().getId())).toList();
        List<QuoteRow> quoteRows = own.stream()
            .filter((q) -> q.getStatus() != QuoteStatus.DRAFT && q.getStatus() != QuoteStatus.ARCHIVED)
            .sorted(Comparator.comparing(Quote::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
            .map((q) -> new QuoteRow(q.getQuoteNumber(), q.getTitle(), q.getStatus().name(),
                q.getStatus() == QuoteStatus.REQUEST ? null : q.getTotalAmount(), q.getValidityDate(),
                q.getStatus() == QuoteStatus.SENT ? q.getShareToken() : null))
            .toList();
        List<Project> jobs = projects.findByTenantId(tenantId).stream().filter((p) -> p.getCustomer() != null && cid.equals(p.getCustomer().getId())).toList();
        LocalDateTime now = LocalDateTime.now();
        List<VisitRow> visits = jobs.stream()
            .filter((p) -> p.getScheduledStart() != null && !p.getScheduledStart().isBefore(now.minusHours(12)))
            .sorted(Comparator.comparing(Project::getScheduledStart))
            .map((p) -> new VisitRow(p.getCode(), p.getName(), p.getScheduledStart(), p.getScheduledEnd(), p.getSiteAddress(),
                p.getVisitStatus() == null ? "SCHEDULED" : p.getVisitStatus()))
            .toList();
        List<JobRow> jobRows = jobs.stream()
            .filter((p) -> p.getStatus() != com.erp.backend.enums.ProjectStatus.CANCELLED && p.getStatus() != com.erp.backend.enums.ProjectStatus.LEAD)
            .sorted(Comparator.comparing(Project::getStartDate, Comparator.nullsLast(Comparator.reverseOrder())))
            .limit(50)
            .map((p) -> new JobRow(p.getCode(), p.getName(), p.getStatus().name(), p.getStartDate(), p.getEndDate()))
            .toList();
        List<InvoiceController.InvoiceSummary> invoiceRows = invoices.findByTenantId(tenantId).stream()
            .filter((i) -> i.getCustomer() != null && cid.equals(i.getCustomer().getId()) && i.getStatus() != InvoiceStatus.DRAFT)
            .sorted(Comparator.comparing(com.erp.backend.entities.Invoice::getIssueDate, Comparator.nullsLast(Comparator.reverseOrder())))
            .limit(50)
            .map(InvoiceController.InvoiceSummary::from)
            .toList();
        link.setLastUsedAt(Instant.now());
        var form = forms.findByTenantId(tenantId).orElse(null);
        return new Hub(CompanyController.CompanyResponse.from(customer.getTenant()), customer.getName(),
            joinAddress(customer.getAddress(), customer.getPostalCode(), customer.getCity()), quoteRows, visits, jobRows, invoiceRows,
            form == null ? List.of() : services(form));
    }

    @PostMapping("/customer/{token}/request")
    @Transactional
    public Sent customerRequest(@PathVariable String token, @RequestBody NewRequest input) {
        PortalRows.Link link = openLink(token);
        Customer customer = customers.findByIdAndTenantId(link.getCustomerId(), link.getTenantId()).orElseThrow(this::expired);
        String description = text(input.description(), 2000);
        if (description == null) throw bad("Kerro lyhyesti, mitä tarvitset.");
        String address = text(input.address(), 300);
        createRequest(link.getTenantId(), customer, text(input.service(), 120), description, input.preferredDate(),
            address == null ? joinAddress(customer.getAddress(), customer.getPostalCode(), customer.getCity()) : address,
            List.of(customer.getName(), customer.getPhone() == null ? "" : customer.getPhone(), customer.getEmail() == null ? "" : customer.getEmail()),
            "Asiakasportaali");
        return new Sent(true, "Kiitos! Pyyntösi on vastaanotettu. Otamme yhteyttä pian.");
    }

    // ---- helpers ----

    private Quote createRequest(Long tenantId, Customer customer, String service, String description, LocalDate preferred, String address,
                                List<String> contact, String source) {
        StringBuilder text = new StringBuilder(description);
        if (preferred != null) text.append("\n\nToivottu ajankohta: ").append(preferred.format(java.time.format.DateTimeFormatter.ofPattern("d.M.yyyy")));
        if (address != null && !address.isBlank()) text.append("\nKohteen osoite: ").append(address);
        String who = String.join(", ", contact.stream().filter((s) -> s != null && !s.isBlank()).toList());
        if (!who.isBlank()) text.append("\nYhteystiedot: ").append(who);
        String title = service != null ? service : description.length() > 60 ? description.substring(0, 57) + "…" : description;
        Quote quote = quotesService.createRequest(tenantId,
            new QuoteCalculationService.QuoteRequest(customer.getId(), customer.getName(), title, null, null, null, null), text.toString());
        quote.setSource(source);
        quote.setFollowUpDate(LocalDate.now().plusDays(1));
        quotes.save(quote);
        Tenant tenant = tenant(tenantId);
        try {
            push.notify(tenantId, push.office(tenantId), "Uusi tarjouspyyntö", customer.getName() + ": " + title, Map.of("type", "quote-request"));
        } catch (RuntimeException e) {
            // The request is saved; a failed push only means the office sees it on the next visit.
        }
        if (tenant.getEmail() != null && !tenant.getEmail().isBlank()) {
            emails.queue(tenantId, "request-" + quote.getId(), tenant.getEmail(), "Uusi tarjouspyyntö: " + title,
                source + ":\n\n" + text + "\n\nAvaa Kentässä: Asiakkaat > Tarjoukset > Pyynnöt.");
        }
        return quote;
    }

    private Customer findOrCreateCustomer(Long tenantId, String name, String email, String phone, String street, String postalCode, String city) {
        if (email != null) {
            var known = customers.findByTenantId(tenantId).stream()
                .filter((c) -> email.equalsIgnoreCase(c.getEmail()) || email.equalsIgnoreCase(c.getInvoiceEmail())).findFirst();
            if (known.isPresent()) return known.get();
        }
        Customer created = customerService.createCustomer(tenantId, name, email, text(city, 100));
        created = customerService.updateCustomer(tenantId, created.getId(), name, email, phone, text(city, 100), text(street, 300), null, "PRIVATE");
        if (text(postalCode, 10) != null && postalCode.strip().matches("[A-Za-z0-9 -]{3,10}")) {
            created = customerService.setDetails(tenantId, created.getId(), new CustomerService.Details(postalCode.strip(), null, null, null, null, null,
                null, null, null, null));
        }
        return created;
    }

    private PortalRows.Form openForm(String key) {
        return forms.findByFormKey(key).filter(PortalRows.Form::isEnabled).filter((f) -> tenant(f.getTenantId()).isActive())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Lomake ei ole käytössä."));
    }

    private PortalRows.Link openLink(String token) {
        if (token == null || token.length() < 20) throw expired();
        PortalRows.Link link = links.findByTokenHash(hash(token)).orElseThrow(this::expired);
        if (link.getExpiresAt().isBefore(Instant.now()) || !tenant(link.getTenantId()).isActive()) throw expired();
        return link;
    }

    private ResponseStatusException expired() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Linkki ei ole voimassa. Pyydä uusi kirjautumislinkki.");
    }

    private Tenant tenant(Long id) {
        return tenants.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Yritystä ei löydy."));
    }

    static List<String> services(PortalRows.Form form) {
        if (form.getServices() == null) return List.of();
        return Arrays.stream(form.getServices().split("\n")).map(String::strip).filter((s) -> !s.isEmpty()).toList();
    }

    private static String thanks(PortalRows.Form form) {
        return form.getThanks() == null || form.getThanks().isBlank() ? "Kiitos yhteydenotosta! Palaamme asiaan pian." : form.getThanks();
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static String joinAddress(String street, String postalCode, String city) {
        String s = text(street, 300);
        String town = String.join(" ", new ArrayList<>(List.of(Objects.toString(text(postalCode, 10), ""), Objects.toString(text(city, 100), "")))).strip();
        if (s != null && !town.isEmpty() && s.contains(town)) return s;
        return String.join(", ", List.of(s == null ? "" : s, town).stream().filter((x) -> !x.isEmpty()).toList());
    }

    static String text(String value, int max) {
        if (value == null || value.isBlank()) return null;
        String v = value.strip();
        return v.length() > max ? v.substring(0, max) : v;
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
