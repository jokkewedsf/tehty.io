package com.erp.backend.services;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.email.EmailOutbox;
import com.erp.backend.entities.Invoice;
import com.erp.backend.entities.User;
import com.erp.backend.enums.InvoiceStatus;
import com.erp.backend.repositories.InvoiceRepository;
import com.erp.backend.settings.CompanySettingsService;

/** Payment reminder (maksumuistutus): emails the customer the company's reminder text with the invoice's payment details. */
@Service
public class InvoiceReminders {

    private static final DateTimeFormatter FI = DateTimeFormatter.ofPattern("d.M.yyyy");

    private final InvoiceService invoices;
    private final InvoiceRepository repository;
    private final CompanySettingsService settings;
    private final EmailOutbox email;
    private final AuditService audit;

    public InvoiceReminders(InvoiceService invoices, InvoiceRepository repository, CompanySettingsService settings, EmailOutbox email, AuditService audit) {
        this.invoices = invoices;
        this.repository = repository;
        this.settings = settings;
        this.email = email;
        this.audit = audit;
    }

    @Transactional
    public Invoice send(User user, Long invoiceId) {
        Long tenantId = user.getTenant().getId();
        Invoice invoice = invoices.findById(tenantId, invoiceId);
        if (invoice.getStatus() != InvoiceStatus.SENT && invoice.getStatus() != InvoiceStatus.OVERDUE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Muistutuksen voi lähettää vain avoimesta laskusta.");
        }
        if (invoice.getDueDate() == null || !invoice.getDueDate().isBefore(LocalDate.now())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Lasku ei ole vielä erääntynyt.");
        }
        String to = invoice.getCustomer() == null ? null : invoice.getCustomer().getEmail();
        if (to == null || to.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Asiakkaalla ei ole sähköpostiosoitetta.");
        String text = settings.get(tenantId).invoicing().reminderText();
        String body = text + "\n\n"
            + "Lasku: " + invoice.getNumber() + "\n"
            + "Eräpäivä: " + invoice.getDueDate().format(FI) + "\n"
            + "Summa: " + invoice.getTotal().toPlainString().replace('.', ',') + " €\n"
            + "Viitenumero: " + invoice.getReferenceNumber() + "\n"
            + (invoice.getSellerIban() == null ? "" : "Tilinumero: " + FinnishIban.format(invoice.getSellerIban()) + "\n")
            + "\nYstävällisin terveisin\n" + invoice.getSellerName();
        email.queue(tenantId, "reminder-" + invoice.getId() + "-" + LocalDate.now(), to.strip(), "Maksumuistutus: lasku " + invoice.getNumber(), body);
        invoice.setRemindedAt(Instant.now());
        audit.record("invoice.reminder", "Invoice", invoice.getId(), to);
        return repository.save(invoice);
    }
}
