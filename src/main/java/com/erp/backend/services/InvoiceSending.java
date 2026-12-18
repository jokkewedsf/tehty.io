package com.erp.backend.services;

import java.math.RoundingMode;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.email.EmailOutbox;
import com.erp.backend.entities.Invoice;
import com.erp.backend.entities.User;
import com.erp.backend.enums.InvoiceStatus;
import com.erp.backend.repositories.InvoiceRepository;

/**
 * Sending an invoice the way the customer wants it (Laskun kieli and Lähetystapa on the customer card):
 * by email in the customer's language with everything needed to pay (amount, due date, account,
 * reference, virtual barcode), or marked as sent when it went as an e-invoice or on paper.
 */
@Service
public class InvoiceSending {

    public static final Set<String> DELIVERIES = Set.of("EMAIL", "EINVOICE", "PAPER");

    private static final Map<String, Map<String, String>> TEXT = Map.of(
        "fi", Map.of("subject", "Lasku %s", "hello", "Hei,\n\nohessa laskumme. Maksathan sen eräpäivään mennessä.", "number", "Lasku", "due", "Eräpäivä",
            "amount", "Summa", "reference", "Viitenumero", "account", "Tilinumero", "barcode", "Virtuaaliviivakoodi", "bye", "Ystävällisin terveisin"),
        "sv", Map.of("subject", "Faktura %s", "hello", "Hej,\n\nhär är vår faktura. Vänligen betala den senast på förfallodagen.", "number", "Faktura",
            "due", "Förfallodag", "amount", "Belopp", "reference", "Referensnummer", "account", "Kontonummer", "barcode", "Virtuell streckkod", "bye", "Med vänliga hälsningar"),
        "en", Map.of("subject", "Invoice %s", "hello", "Hello,\n\nplease find our invoice below. Kindly pay it by the due date.", "number", "Invoice",
            "due", "Due date", "amount", "Amount", "reference", "Reference number", "account", "Account (IBAN)", "barcode", "Virtual barcode", "bye", "Kind regards"));

    private final InvoiceService invoices;
    private final InvoiceRepository repository;
    private final EmailOutbox email;
    private final AuditService audit;

    public InvoiceSending(InvoiceService invoices, InvoiceRepository repository, EmailOutbox email, AuditService audit) {
        this.invoices = invoices;
        this.repository = repository;
        this.email = email;
        this.audit = audit;
    }

    /** fi, sv or en: the customer's invoice language, Finnish when not set. */
    public static String languageOf(Invoice invoice) {
        String lang = invoice.getCustomer() == null ? null : invoice.getCustomer().getInvoiceLanguage();
        return lang != null && TEXT.containsKey(lang) ? lang : "fi";
    }

    /** The customer's way of receiving invoices; without one, email when there is an address, else paper. */
    public static String deliveryOf(Invoice invoice) {
        var customer = invoice.getCustomer();
        if (customer == null) return "PAPER";
        if (customer.getInvoiceDelivery() != null && DELIVERIES.contains(customer.getInvoiceDelivery())) return customer.getInvoiceDelivery();
        if (customer.getEinvoiceAddress() != null && !customer.getEinvoiceAddress().isBlank()) return "EINVOICE";
        return invoiceEmailOf(customer) != null ? "EMAIL" : "PAPER";
    }

    /** Where e-mailed invoices go: the customer's invoicing e-mail, else its general e-mail. */
    public static String invoiceEmailOf(com.erp.backend.entities.Customer customer) {
        if (customer == null) return null;
        if (customer.getInvoiceEmail() != null && !customer.getInvoiceEmail().isBlank()) return customer.getInvoiceEmail();
        return customer.getEmail() != null && !customer.getEmail().isBlank() ? customer.getEmail() : null;
    }

    @Transactional
    public Invoice sendEmail(User user, Long invoiceId, String to) {
        Long tenantId = user.getTenant().getId();
        Invoice invoice = open(tenantId, invoiceId);
        String recipient = to != null && !to.isBlank() ? to.strip() : invoiceEmailOf(invoice.getCustomer());
        if (recipient == null || recipient.isBlank() || !recipient.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Asiakkaalla ei ole kelvollista sähköpostiosoitetta.");
        }
        Map<String, String> t = TEXT.get(languageOf(invoice));
        DateTimeFormatter date = DateTimeFormatter.ofPattern("d.M.yyyy");
        StringBuilder body = new StringBuilder(t.get("hello")).append("\n\n")
            .append(t.get("number")).append(": ").append(invoice.getNumber()).append('\n')
            .append(t.get("due")).append(": ").append(invoice.getDueDate() == null ? "" : invoice.getDueDate().format(date)).append('\n')
            .append(t.get("amount")).append(": ").append(invoice.getTotal().setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',')).append(" €\n")
            .append(t.get("reference")).append(": ").append(invoice.getReferenceNumber()).append('\n');
        if (invoice.getSellerIban() != null) body.append(t.get("account")).append(": ").append(FinnishIban.format(invoice.getSellerIban())).append('\n');
        String code = barcode(invoice);
        if (code != null) body.append(t.get("barcode")).append(": ").append(code).append('\n');
        if (invoice.getExtraText() != null && !invoice.getExtraText().isBlank()) body.append('\n').append(invoice.getExtraText().strip()).append('\n');
        body.append('\n').append(t.get("bye")).append('\n').append(invoice.getSellerName());
        email.queue(tenantId, "invoice-" + invoice.getId() + "-" + Instant.now().toEpochMilli(), recipient, String.format(t.get("subject"), invoice.getNumber()), body.toString());
        return sent(invoice, "EMAIL", recipient);
    }

    /** For an invoice that went as an e-invoice (through the operator) or by post. */
    @Transactional
    public Invoice markSent(User user, Long invoiceId, String via) {
        if (!"EINVOICE".equals(via) && !"PAPER".equals(via)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Lähetystapa on EINVOICE tai PAPER.");
        return sent(open(user.getTenant().getId(), invoiceId), via, null);
    }

    private Invoice open(Long tenantId, Long invoiceId) {
        Invoice invoice = invoices.findById(tenantId, invoiceId);
        if (invoice.getStatus() == InvoiceStatus.DRAFT) throw new ResponseStatusException(HttpStatus.CONFLICT, "Viimeistele luonnos ennen lähettämistä.");
        return invoice;
    }

    private Invoice sent(Invoice invoice, String via, String to) {
        invoice.setSentAt(Instant.now());
        invoice.setSentVia(via);
        audit.record("invoice.sent", "Invoice", invoice.getId(), via + (to == null ? "" : " " + to));
        return repository.save(invoice);
    }

    /**
     * Pankkiviivakoodi version 4 (54 digits) for a Finnish IBAN and a Finnish reference; null when the
     * invoice cannot have one (another country's account, an RF reference, or an amount too large).
     */
    static String barcode(Invoice invoice) {
        String iban = FinnishIban.compact(invoice.getSellerIban());
        String reference = invoice.getReferenceNumber() == null ? "" : invoice.getReferenceNumber().replaceAll("\\s", "");
        if (iban == null || !FinnishIban.isValid(iban) || !reference.matches("\\d{2,20}") || invoice.getTotal() == null) return null;
        long cents = invoice.getTotal().movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact();
        if (cents < 0 || cents > 99_999_999L) return null;
        String due = invoice.getDueDate() == null ? "000000" : invoice.getDueDate().format(DateTimeFormatter.ofPattern("yyMMdd"));
        return "4" + iban.substring(2) + String.format("%06d%02d", cents / 100, cents % 100) + "000" + "0".repeat(20 - reference.length()) + reference + due;
    }
}
