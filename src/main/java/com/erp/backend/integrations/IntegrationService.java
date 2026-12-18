package com.erp.backend.integrations;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.billing.Plan;
import com.erp.backend.billing.Plans;
import com.erp.backend.entities.Invoice;
import com.erp.backend.entities.PurchaseInvoice;
import com.erp.backend.entities.User;
import com.erp.backend.enums.InvoiceStatus;
import com.erp.backend.enums.Role;
import com.erp.backend.orders.OrderRows;
import com.erp.backend.orders.PurchaseOrderRepository;
import com.erp.backend.repositories.InvoiceRepository;
import com.erp.backend.services.AuditService;
import com.erp.backend.services.PurchaseInvoiceService;
import com.erp.backend.services.SecretCipher;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Integrations with accounting systems and e-invoice operators. Works today by Finvoice files:
 * sales invoices go out in a batch (each invoice once per system), supplier e-invoices come in as
 * purchase invoices and are matched to purchase orders. API credentials can be saved (encrypted,
 * Yritys plan) for the live connection that each vendor's partner access will enable.
 */
@Service
public class IntegrationService {

    /** Field-injected so the constructor stays as it was. */
    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.workforce.Workforce workforce;
    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.settings.CompanySettingsService companySettings;
    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.repositories.ProjectRepository projects;

    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.repositories.UserRepository users;


    private static final ObjectMapper JSON = new ObjectMapper();

    public record Card(String provider, String label, String kind, String description, List<String> transfers, boolean salesInvoices,
                       boolean purchaseInvoices, boolean payroll, boolean connected, String mode,
                       boolean hasCredentials, String connectedByName, Instant connectedAt, Instant lastTransferAt, int waitingInvoices,
                       String apiStatus) {
    }

    public record TransferView(Long id, String provider, String direction, String entityType, Long entityId, String documentNumber, String status,
                               String message, String batchName, String createdByName, Instant createdAt) {
        static TransferView of(IntegrationRows.Transfer t) {
            return new TransferView(t.getId(), t.getProvider(), t.getDirection(), t.getEntityType(), t.getEntityId(), t.getDocumentNumber(), t.getStatus(),
                t.getMessage(), t.getBatchName(), t.getCreatedByName(), t.getCreatedAt());
        }
    }

    public record Batch(String fileName, byte[] zip, int invoices) {
    }

    public record Imported(Long purchaseInvoiceId, String supplierName, String invoiceNumber, java.math.BigDecimal netAmount, String orderNumber,
                           boolean orderLinked, String message) {
    }

    private final IntegrationConnectionRepository connections;
    private final IntegrationTransferRepository transfers;
    private final InvoiceRepository invoices;
    private final PurchaseInvoiceService purchaseInvoices;
    private final PurchaseOrderRepository orders;
    private final SecretCipher cipher;
    private final Plans plans;
    private final AuditService audit;
    private final TransferLog failures;
    private final com.erp.backend.repositories.TimesheetEntryRepository hours;

    public IntegrationService(IntegrationConnectionRepository connections, IntegrationTransferRepository transfers, InvoiceRepository invoices,
                              PurchaseInvoiceService purchaseInvoices, PurchaseOrderRepository orders, SecretCipher cipher, Plans plans, AuditService audit,
                              TransferLog failures, com.erp.backend.repositories.TimesheetEntryRepository hours) {
        this.failures = failures;
        this.hours = hours;
        this.connections = connections;
        this.transfers = transfers;
        this.invoices = invoices;
        this.purchaseInvoices = purchaseInvoices;
        this.orders = orders;
        this.cipher = cipher;
        this.plans = plans;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<Card> cards(User user) {
        requireOffice(user);
        Long tenantId = user.getTenant().getId();
        List<Invoice> sent = sendable(tenantId);
        List<Card> cards = new ArrayList<>();
        for (Provider p : Provider.values()) {
            IntegrationRows.Connection c = connections.findByTenantIdAndProvider(tenantId, p.name()).orElse(null);
            int waiting = c == null ? 0 : (int) sent.stream().filter((i) -> !transferred(tenantId, p, i.getId())).count();
            String apiStatus = c != null && "API".equals(c.getMode())
                ? "Tunnukset tallennettu. Suora rajapintayhteys otetaan käyttöön, kun " + p.apiNeeds() + " ovat saatavilla; siihen asti siirrot tehdään tiedostona."
                : "Suora rajapintayhteys vaatii: " + p.apiNeeds() + ".";
            cards.add(new Card(p.name(), p.label(), p.kind().name(), p.description(), p.transfers(), p.salesInvoices(), p.purchaseInvoices(), p.payroll(), c != null, c == null ? null : c.getMode(),
                c != null && c.getCredentialsEncrypted() != null, c == null ? null : c.getConnectedByName(), c == null ? null : c.getConnectedAt(),
                c == null ? null : c.getLastTransferAt(), waiting, apiStatus));
        }
        return cards;
    }

    /** Turns a system on for file transfers, or saves API credentials (encrypted; Yritys plan). Owner only. */
    @Transactional
    public Card connect(User user, Provider provider, String mode, Map<String, String> credentials) {
        if (user.getRole() != Role.OWNER) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Integraatiot ottaa käyttöön yrityksen omistaja.");
        if (!"FILE".equals(mode) && !"API".equals(mode)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tapa on FILE tai API.");
        Long tenantId = user.getTenant().getId();
        IntegrationRows.Connection c = connections.findByTenantIdAndProvider(tenantId, provider.name()).orElseGet(IntegrationRows.Connection::new);
        c.setTenantId(tenantId);
        c.setProvider(provider.name());
        c.setMode(mode);
        if ("API".equals(mode)) {
            plans.require(user.getTenant(), Plan.Feature.INTEGRATIONS);
            Map<String, String> clean = new LinkedHashMap<>();
            if (credentials != null) credentials.forEach((k, v) -> { if (k != null && v != null && !v.isBlank() && k.length() <= 60 && v.length() <= 2000) clean.put(k, v.strip()); });
            if (clean.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Anna järjestelmän rajapintatunnukset.");
            try {
                c.setCredentialsEncrypted(cipher.encrypt(JSON.writeValueAsString(clean), tenantId));
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        } else {
            c.setCredentialsEncrypted(null);
        }
        c.setConnectedByName(name(user));
        c.setConnectedAt(Instant.now());
        c.setLastError(null);
        connections.save(c);
        audit.record("INTEGRATION_CONNECTED", "Integration", c.getId(), provider.name() + " " + mode);
        return cards(user).stream().filter((card) -> card.provider().equals(provider.name())).findFirst().orElseThrow();
    }

    @Transactional
    public void disconnect(User user, Provider provider) {
        if (user.getRole() != Role.OWNER) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Integraatiot poistaa yrityksen omistaja.");
        connections.findByTenantIdAndProvider(user.getTenant().getId(), provider.name()).ifPresent((c) -> {
            connections.delete(c);
            audit.record("INTEGRATION_DISCONNECTED", "Integration", c.getId(), provider.name());
        });
    }

    /** Sales invoices not yet sent to this system as Finvoice files in a ZIP; each is logged as transferred. */
    @Transactional
    public Batch exportInvoices(User user, Provider provider, boolean includeAlreadySent) {
        requireOffice(user);
        Long tenantId = user.getTenant().getId();
        if (!provider.salesInvoices()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, provider.label() + " ei vastaanota myyntilaskuja.");
        IntegrationRows.Connection c = connection(tenantId, provider);
        List<Invoice> chosen = sendable(tenantId).stream()
            .filter((i) -> includeAlreadySent || !transferred(tenantId, provider, i.getId()))
            .sorted(Comparator.comparing(Invoice::getNumber)).toList();
        if (chosen.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Ei uusia laskuja siirrettäväksi.");
        String batch = provider.name().toLowerCase() + "-laskut-" + LocalDate.now() + ".zip";
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (Invoice invoice : chosen) {
                zip.putNextEntry(new ZipEntry("lasku-" + invoice.getNumber().replaceAll("[^A-Za-z0-9-]", "_") + ".xml"));
                zip.write(FinvoiceWriter.write(invoice).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                zip.closeEntry();
                log(tenantId, provider, "OUT", "INVOICE", invoice.getId(), invoice.getNumber(), "DONE", "Finvoice-tiedostona", batch, name(user));
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        c.setLastTransferAt(Instant.now());
        connections.save(c);
        return new Batch(batch, bytes.toByteArray(), chosen.size());
    }

    /** A supplier's Finvoice e-invoice becomes a purchase invoice; an order number on it links the purchase order. */
    @Transactional
    public Imported importPurchaseInvoice(User user, Provider provider, String fileName, byte[] xml) {
        requireOffice(user);
        Long tenantId = user.getTenant().getId();
        if (!provider.purchaseInvoices()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, provider.label() + " ei välitä ostolaskuja.");
        connection(tenantId, provider);
        plans.require(user.getTenant(), Plan.Feature.PURCHASES);
        FinvoiceReader.Read read;
        try {
            read = FinvoiceReader.read(xml);
        } catch (FinvoiceReader.Invalid e) {
            log(tenantId, provider, "IN", "PURCHASE_INVOICE", null, fileName, "FAILED", e.getMessage(), fileName, name(user));
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
        String description = read.rows().stream().map(FinvoiceReader.Row::name).filter((n) -> n != null).limit(3)
            .reduce((a, b) -> a + ", " + b).orElse(null);
        PurchaseInvoice created;
        try {
            created = purchaseInvoices.create(tenantId, new PurchaseInvoiceService.InvoiceRequest(
                read.supplierName() == null ? "Tuntematon toimittaja" : read.supplierName(), read.supplierBusinessId(), read.invoiceNumber(),
                read.invoiceDate() == null ? LocalDate.now() : read.invoiceDate(), read.dueDate(), read.netAmount(), read.vatAmount(),
                read.reverseCharge(), description == null ? null : description.substring(0, Math.min(250, description.length())),
                safe(() -> com.erp.backend.payments.PurchasePayments.cleanIban(read.iban())), safe(() -> com.erp.backend.payments.PurchasePayments.cleanBic(read.bic())),
                safe(() -> com.erp.backend.payments.PurchasePayments.cleanReference(read.reference()))));
        } catch (RuntimeException e) {
            String message = e instanceof ResponseStatusException r && r.getReason() != null ? r.getReason() : e.getMessage();
            log(tenantId, provider, "IN", "PURCHASE_INVOICE", null, read.invoiceNumber(), "FAILED", message, fileName, name(user));
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message == null ? "Laskua ei voitu tallentaa." : message);
        }
        boolean linked = false;
        if (read.orderNumber() != null) {
            for (OrderRows.Order order : orders.findByTenantIdOrderByCreatedAtDesc(tenantId)) {
                if (order.getNumber().equalsIgnoreCase(read.orderNumber().strip()) && order.getPurchaseInvoiceId() == null) {
                    order.setPurchaseInvoiceId(created.getId());
                    orders.save(order);
                    linked = true;
                    break;
                }
            }
        }
        // Ostolaskuviite: an invoice carrying a job's purchase reference (or its TY- code) is booked to that job in full.
        String booked = null;
        if (!linked && read.orderNumber() != null) {
            String ref = read.orderNumber().strip();
            var job = projects.findByTenantId(tenantId).stream()
                .filter((j) -> ref.equalsIgnoreCase(j.getPurchaseReference()) || ref.equalsIgnoreCase(j.getCode())).findFirst().orElse(null);
            if (job != null && created.getNetAmount() != null && created.getNetAmount().signum() > 0) {
                purchaseInvoices.allocate(tenantId, created.getId(), new PurchaseInvoiceService.AllocationRequest(job.getId(), null, created.getNetAmount(),
                    created.getDescription(), null, null));
                booked = job.getCode();
            }
        }
        String message = linked ? "Yhdistetty tilaukseen " + read.orderNumber() : booked != null ? "Kohdistettu työlle " + booked
            : read.orderNumber() != null ? "Tilausta tai työtä viitteellä " + read.orderNumber() + " ei löytynyt" : "Tallennettu";
        log(tenantId, provider, "IN", "PURCHASE_INVOICE", created.getId(), read.invoiceNumber(), "DONE", message, fileName, name(user));
        return new Imported(created.getId(), created.getSupplierName(), created.getInvoiceNumber(), created.getNetAmount(), read.orderNumber(), linked, message);
    }

    public record Payroll(String fileName, byte[] csv, int rows, java.math.BigDecimal hours, int unapproved) {
    }

    /**
     * Approved hours in a period as payroll material: one row per entry with the person, date, hours,
     * work type (as the pay type) and job. Entries not yet approved are left out and counted, so the
     * office can approve them first. The same CSV suits each payroll system's import (semicolons,
     * decimal comma, UTF-8 with BOM); the columns are mapped once in the payroll system.
     */
    @Transactional
    public Payroll exportPayroll(User user, Provider provider, LocalDate from, LocalDate to) {
        requireOffice(user);
        if (!provider.payroll()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, provider.label() + " ei ole palkanlaskentajärjestelmä.");
        if (from == null || to == null || to.isBefore(from) || from.plusDays(62).isBefore(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Valitse jakso, enintään kaksi kuukautta.");
        }
        Long tenantId = user.getTenant().getId();
        IntegrationRows.Connection c = connection(tenantId, provider);
        List<com.erp.backend.entities.TimesheetEntry> entries = hours.findByTenantAndDateRange(tenantId, from, to);
        List<com.erp.backend.entities.TimesheetEntry> approved = entries.stream()
            .filter((e) -> e.getStatus() == com.erp.backend.enums.TimesheetStatus.APPROVED)
            .sorted(Comparator.comparing((com.erp.backend.entities.TimesheetEntry e) -> e.getUser().getId()).thenComparing(com.erp.backend.entities.TimesheetEntry::getWorkDate))
            .toList();
        int unapproved = (int) entries.stream().filter((e) -> e.getStatus() == com.erp.backend.enums.TimesheetStatus.SUBMITTED
            || e.getStatus() == com.erp.backend.enums.TimesheetStatus.DRAFT).count();
        if (approved.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Jaksolla ei ole hyväksyttyjä tunteja." + (unapproved > 0 ? " Hyväksymättä " + unapproved + " kirjausta." : ""));
        // Hours, then approved absences (hours per weekday) and expense claims (amount in euros). The person number is
        // the payroll number set in Palkat, or Kenttä's user number.
        var payRows = workforce.payRows(tenantId);
        var people = new java.util.HashMap<Long, com.erp.backend.entities.User>();
        java.util.function.Function<Long, String> number = (id) -> {
            var p = payRows.get(id);
            return p != null && p.getEmployeeNumber() != null ? cell(p.getEmployeeNumber()) : String.valueOf(id);
        };
        java.time.format.DateTimeFormatter fi = java.time.format.DateTimeFormatter.ofPattern("d.M.yyyy");
        StringBuilder csv = new StringBuilder("\ufeffHenkilönumero;Henkilö;Sähköposti;Päivä;Tunnit;Palkkalaji;Työlaji;Työ;Kuvaus;Määrä;Euroa;Palkkaryhmä\r\n");
        java.math.BigDecimal total = java.math.BigDecimal.ZERO;
        for (var e : approved) {
            var u = e.getUser();
            people.put(u.getId(), u);
            var w = e.getWorkType();
            java.math.BigDecimal h = e.getTotalHours() == null ? java.math.BigDecimal.ZERO : e.getTotalHours();
            total = total.add(h);
            var p = payRows.get(u.getId());
            csv.append(String.join(";", number.apply(u.getId()), cell((u.getFirstName() + " " + u.getLastName()).strip()), cell(u.getEmail()),
                e.getWorkDate().format(fi), decimal(h),
                cell(w == null ? "TYO" : w.getCode()), cell(w == null ? "Työ" : w.getName()),
                cell(e.getProject() == null ? "" : e.getProject().getCode() + " " + e.getProject().getName()), cell(e.getDescription()), "", "",
                cell(p == null ? null : p.getWageGroup()))).append("\r\n");
        }
        for (com.erp.backend.entities.User u : users.findByTenant(tenantId)) people.putIfAbsent(u.getId(), u);
        int extra = 0;
        // Pay supplements under the company's collective agreement: a row per person, day and supplement, hours and
        // (for the euro supplements) euros, with the payroll code set in Asetukset > Työehtosopimus.
        var agreement = companySettings.get(tenantId).agreement();
        if (agreement.inUse()) {
            var codes = agreement.payrollCodes();
            var supplementDays = workforce.supplementDays(tenantId, agreement, from, to);
            for (var item : new java.util.TreeMap<>(supplementDays).entrySet()) {
                var u = people.get(item.getKey());
                var p = payRows.get(item.getKey());
                for (var d : item.getValue()) {
                    Object[][] parts = {
                        {"OT1", "Ylityö " + agreement.overtimeFirstPercent().stripTrailingZeros().toPlainString() + " %", d.ot1(), null},
                        {"OT2", "Ylityö " + agreement.overtimeLaterPercent().stripTrailingZeros().toPlainString() + " %", d.ot2(), null},
                        {"WEEKLY_OT", "Viikkoylityö " + agreement.weeklyOvertimePercent().stripTrailingZeros().toPlainString() + " %", d.weeklyOt(), null},
                        {"EVENING", "Iltatyölisä", d.evening(), agreement.eveningEuro()},
                        {"NIGHT", "Yötyölisä", d.night(), agreement.nightEuro()},
                        {"SATURDAY", "Lauantailisä", d.saturday(), agreement.saturdayEuro()},
                        {"SUNDAY", "Sunnuntai- ja pyhätyö " + agreement.sundayPercent().stripTrailingZeros().toPlainString() + " %", d.sunday(), null},
                    };
                    for (Object[] part : parts) {
                        java.math.BigDecimal h = (java.math.BigDecimal) part[2];
                        if (h.signum() <= 0) continue;
                        java.math.BigDecimal rate = (java.math.BigDecimal) part[3];
                        if (rate != null && rate.signum() == 0) continue;
                        csv.append(String.join(";", number.apply(item.getKey()), cell(u == null ? "" : (u.getFirstName() + " " + u.getLastName()).strip()),
                            cell(u == null ? "" : u.getEmail()), d.date().format(fi), decimal(h), cell(codes.getOrDefault((String) part[0], (String) part[0])),
                            cell((String) part[1]), "", "", "", rate == null ? "" : decimal(h.multiply(rate).setScale(2, java.math.RoundingMode.HALF_UP)),
                            cell(p == null ? null : p.getWageGroup()))).append("\r\n");
                        extra++;
                    }
                }
            }
        }
        var kinds = workforce.kindsOf(tenantId);
        for (var a : workforce.approvedAbsences(tenantId, from, to)) {
            var u = people.get(a.getUserId());
            var p = payRows.get(a.getUserId());
            java.math.BigDecimal perDay = a.getHoursPerDay() != null ? a.getHoursPerDay() : p != null ? p.getDailyHours() : new java.math.BigDecimal("7.50");
            for (java.time.LocalDate d = a.getStartDate().isBefore(from) ? from : a.getStartDate(); !d.isAfter(a.getEndDate()) && !d.isAfter(to); d = d.plusDays(1)) {
                if (d.getDayOfWeek() == java.time.DayOfWeek.SATURDAY || d.getDayOfWeek() == java.time.DayOfWeek.SUNDAY) continue;
                csv.append(String.join(";", number.apply(a.getUserId()), cell(u == null ? "" : (u.getFirstName() + " " + u.getLastName()).strip()), cell(u == null ? "" : u.getEmail()),
                    d.format(fi), decimal(perDay), cell(com.erp.backend.workforce.Workforce.payrollCodeOf(kinds.absences(), a.getKind())),
                    cell(com.erp.backend.workforce.Workforce.labelOf(kinds.absences(), a.getKind(), com.erp.backend.workforce.Workforce.ABSENCE_KINDS)), "", cell(a.getNote()), "", "",
                    cell(p == null ? null : p.getWageGroup()))).append("\r\n");
                extra++;
            }
        }
        for (var x : workforce.approvedExpenses(tenantId, from, to)) {
            var u = people.get(x.getUserId());
            var p = payRows.get(x.getUserId());
            csv.append(String.join(";", number.apply(x.getUserId()), cell(u == null ? "" : (u.getFirstName() + " " + u.getLastName()).strip()), cell(u == null ? "" : u.getEmail()),
                x.getClaimDate().format(fi), "", cell(com.erp.backend.workforce.Workforce.payrollCodeOf(kinds.expenses(), x.getKind())),
                cell(com.erp.backend.workforce.Workforce.labelOf(kinds.expenses(), x.getKind(), com.erp.backend.workforce.Workforce.EXPENSE_KINDS)), "",
                cell(x.getRoute() != null ? x.getRoute() : x.getDescription()), decimal(x.getQuantity()), decimal(x.getAmount()),
                cell(p == null ? null : p.getWageGroup()))).append("\r\n");
            extra++;
        }
        String period = from.format(java.time.format.DateTimeFormatter.ofPattern("d.M.yyyy")) + "–" + to.format(java.time.format.DateTimeFormatter.ofPattern("d.M.yyyy"));
        String fileName = "palkka-aineisto-" + provider.name().toLowerCase() + "-" + from + "-" + to + ".csv";
        log(tenantId, provider, "OUT", "PAYROLL", null, period, "DONE",
            approved.size() + " kirjausta" + (extra > 0 ? " ja " + extra + " poissaolo- tai korvausriviä" : "") + ", " + total.stripTrailingZeros().toPlainString().replace('.', ',') + " h" + (unapproved > 0 ? "; hyväksymättä " + unapproved : ""), fileName, name(user));
        c.setLastTransferAt(Instant.now());
        connections.save(c);
        return new Payroll(fileName, csv.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8), approved.size(), total, unapproved);
    }

    private static String decimal(java.math.BigDecimal value) {
        return value == null ? "" : value.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }

    private static String cell(String value) {
        if (value == null) return "";
        String safe = value.replace("\r", " ").replace("\n", " ").replace(";", ",");
        if (!safe.isEmpty() && "=+-@".indexOf(safe.charAt(0)) >= 0) safe = "'" + safe;
        return safe;
    }

    @Transactional(readOnly = true)
    public List<TransferView> log(User user) {
        requireOffice(user);
        return transfers.findTop200ByTenantIdOrderByCreatedAtDescIdDesc(user.getTenant().getId()).stream().map(TransferView::of).toList();
    }

    private List<Invoice> sendable(Long tenantId) {
        return invoices.findByTenantId(tenantId).stream().filter((i) -> i.getStatus() != InvoiceStatus.DRAFT).toList();
    }

    private boolean transferred(Long tenantId, Provider provider, Long invoiceId) {
        return transfers.existsByTenantIdAndProviderAndEntityTypeAndEntityIdAndStatus(tenantId, provider.name(), "INVOICE", invoiceId, "DONE");
    }

    private IntegrationRows.Connection connection(Long tenantId, Provider provider) {
        return connections.findByTenantIdAndProvider(tenantId, provider.name())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, provider.label() + " ei ole käytössä. Ota se käyttöön ensin."));
    }

    private void log(Long tenantId, Provider provider, String direction, String type, Long entityId, String number, String status, String message,
                     String batch, String by) {
        IntegrationRows.Transfer t = new IntegrationRows.Transfer();
        t.setTenantId(tenantId);
        t.setProvider(provider.name());
        t.setDirection(direction);
        t.setEntityType(type);
        t.setEntityId(entityId);
        t.setDocumentNumber(number == null ? null : number.substring(0, Math.min(60, number.length())));
        t.setStatus(status);
        t.setMessage(message == null ? null : message.substring(0, Math.min(500, message.length())));
        t.setBatchName(batch == null ? null : batch.substring(0, Math.min(120, batch.length())));
        t.setCreatedByName(by);
        if ("FAILED".equals(status)) failures.failed(t);
        else transfers.save(t);
    }

    private static void requireOffice(User user) {
        if (!user.getRole().actsForOthers()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Integraatiot ovat toimiston tehtävä.");
    }

    private static String name(User user) {
        String full = ((user.getFirstName() == null ? "" : user.getFirstName()) + " " + (user.getLastName() == null ? "" : user.getLastName())).trim();
        return full.isEmpty() ? user.getEmail() : full;
    }

    /** A value read from an e-invoice that does not pass the check is left out rather than refusing the invoice. */
    private static String safe(java.util.function.Supplier<String> value) {
        try {
            return value.get();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
