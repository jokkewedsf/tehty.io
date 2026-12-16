package com.erp.backend.payments;

import java.io.StringWriter;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.PurchaseInvoice;
import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.User;
import com.erp.backend.repositories.PurchaseInvoiceRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.services.AuditService;

/**
 * Paying purchase invoices (as in Finago Ecom): the office approves an invoice, then picks approved
 * ones into a SEPA credit transfer file (ISO 20022 pain.001.001.03) that the bank's web service
 * accepts. Making the file marks the invoices paid on the payment date; a mistake can be undone.
 */
@Service
public class PurchasePayments {

    public record PaymentFile(String fileName, String xml, int count, BigDecimal total) {
    }

    private static final ZoneId ZONE = ZoneId.of("Europe/Helsinki");

    private final PurchaseInvoiceRepository invoices;
    private final TenantRepository tenants;
    private final AuditService audit;

    public PurchasePayments(PurchaseInvoiceRepository invoices, TenantRepository tenants, AuditService audit) {
        this.invoices = invoices;
        this.tenants = tenants;
        this.audit = audit;
    }

    @Transactional
    public PurchaseInvoice approve(User user, Long tenantId, Long invoiceId) {
        PurchaseInvoice invoice = invoice(tenantId, invoiceId);
        if ("PAID".equals(invoice.getPaymentStatus())) throw conflict("Lasku on jo maksettu.");
        if (invoice.getSupplierIban() == null) throw bad("Lisää toimittajan tilinumero (IBAN) ennen hyväksyntää.");
        if (invoice.total().signum() <= 0) throw bad("Maksettavaa ei ole.");
        invoice.setPaymentStatus("APPROVED");
        invoice.setApprovedByName(name(user));
        invoice.setApprovedAt(LocalDateTime.now(ZONE));
        audit.record("purchase.approved", "PurchaseInvoice", invoice.getId(), invoice.getInvoiceNumber());
        return invoice;
    }

    /** Back to open: an approval withdrawn, or a payment the bank did not make. */
    @Transactional
    public PurchaseInvoice reopen(User user, Long tenantId, Long invoiceId) {
        PurchaseInvoice invoice = invoice(tenantId, invoiceId);
        invoice.setPaymentStatus("OPEN");
        invoice.setApprovedByName(null);
        invoice.setApprovedAt(null);
        invoice.setPaidOn(null);
        audit.record("purchase.reopened", "PurchaseInvoice", invoice.getId(), invoice.getInvoiceNumber());
        return invoice;
    }

    @Transactional
    public PaymentFile paymentFile(User user, Long tenantId, List<Long> invoiceIds, LocalDate paymentDate) {
        if (invoiceIds == null || invoiceIds.isEmpty()) throw bad("Valitse maksettavat laskut.");
        if (invoiceIds.size() > 500) throw bad("Yhteen maksuaineistoon enintään 500 laskua.");
        LocalDate today = LocalDate.now(ZONE);
        LocalDate date = paymentDate == null || paymentDate.isBefore(today) ? today : paymentDate;
        Tenant tenant = tenants.findById(tenantId).orElseThrow();
        String debtorIban = cleanIbanOrNull(tenant.getIban());
        if (debtorIban == null) throw conflict("Lisää yrityksen tilinumero asetuksiin (Yrityksen tiedot).");
        List<PurchaseInvoice> chosen = new ArrayList<>();
        for (Long id : invoiceIds) {
            PurchaseInvoice invoice = invoice(tenantId, id);
            if (!"APPROVED".equals(invoice.getPaymentStatus())) throw conflict("Lasku " + invoice.getInvoiceNumber() + " ei ole hyväksytty maksuun.");
            if (chosen.stream().noneMatch((c) -> c.getId().equals(invoice.getId()))) chosen.add(invoice);
        }
        BigDecimal total = chosen.stream().map(PurchaseInvoice::total).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        String messageId = "KENTTA-" + tenantId + "-" + LocalDateTime.now(ZONE).format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        String xml;
        try {
            xml = write(messageId, tenant, debtorIban, date, chosen, total);
        } catch (XMLStreamException e) {
            throw new IllegalStateException(e);
        }
        for (PurchaseInvoice invoice : chosen) {
            invoice.setPaymentStatus("PAID");
            invoice.setPaidOn(date);
        }
        audit.record("purchase.payment_file", "Tenant", tenantId, chosen.size() + " laskua, " + total + " €");
        return new PaymentFile("maksut-" + date + ".xml", xml, chosen.size(), total);
    }

    private static String write(String messageId, Tenant tenant, String debtorIban, LocalDate date, List<PurchaseInvoice> chosen, BigDecimal total)
        throws XMLStreamException {
        StringWriter out = new StringWriter();
        XMLStreamWriter x = XMLOutputFactory.newInstance().createXMLStreamWriter(out);
        x.writeStartDocument("UTF-8", "1.0");
        x.writeStartElement("Document");
        x.writeDefaultNamespace("urn:iso:std:iso:20022:tech:xsd:pain.001.001.03");
        x.writeStartElement("CstmrCdtTrfInitn");
        x.writeStartElement("GrpHdr");
        text(x, "MsgId", messageId);
        text(x, "CreDtTm", LocalDateTime.now(ZONE).withNano(0).toString());
        text(x, "NbOfTxs", String.valueOf(chosen.size()));
        text(x, "CtrlSum", total.toPlainString());
        x.writeStartElement("InitgPty");
        text(x, "Nm", limit(tenant.getName(), 70));
        x.writeEndElement();
        x.writeEndElement();

        x.writeStartElement("PmtInf");
        text(x, "PmtInfId", messageId + "-1");
        text(x, "PmtMtd", "TRF");
        text(x, "BtchBookg", "false");
        text(x, "NbOfTxs", String.valueOf(chosen.size()));
        text(x, "CtrlSum", total.toPlainString());
        x.writeStartElement("PmtTpInf");
        x.writeStartElement("SvcLvl");
        text(x, "Cd", "SEPA");
        x.writeEndElement();
        x.writeEndElement();
        text(x, "ReqdExctnDt", date.toString());
        x.writeStartElement("Dbtr");
        text(x, "Nm", limit(tenant.getName(), 70));
        x.writeEndElement();
        x.writeStartElement("DbtrAcct");
        x.writeStartElement("Id");
        text(x, "IBAN", debtorIban);
        x.writeEndElement();
        x.writeEndElement();
        x.writeStartElement("DbtrAgt");
        x.writeStartElement("FinInstnId");
        String bic = cleanBicOrNull(tenant.getBic());
        if (bic != null) {
            text(x, "BIC", bic);
        } else {
            x.writeStartElement("Othr");
            text(x, "Id", "NOTPROVIDED");
            x.writeEndElement();
        }
        x.writeEndElement();
        x.writeEndElement();
        text(x, "ChrgBr", "SLEV");

        for (PurchaseInvoice invoice : chosen) {
            x.writeStartElement("CdtTrfTxInf");
            x.writeStartElement("PmtId");
            text(x, "EndToEndId", limit(invoice.getInvoiceNumber() == null ? "PI-" + invoice.getId() : invoice.getInvoiceNumber().replaceAll("[^A-Za-z0-9/-]", ""), 35));
            x.writeEndElement();
            x.writeStartElement("Amt");
            x.writeStartElement("InstdAmt");
            x.writeAttribute("Ccy", "EUR");
            x.writeCharacters(invoice.total().setScale(2, RoundingMode.HALF_UP).toPlainString());
            x.writeEndElement();
            x.writeEndElement();
            if (invoice.getSupplierBic() != null) {
                x.writeStartElement("CdtrAgt");
                x.writeStartElement("FinInstnId");
                text(x, "BIC", invoice.getSupplierBic());
                x.writeEndElement();
                x.writeEndElement();
            }
            x.writeStartElement("Cdtr");
            text(x, "Nm", limit(invoice.getSupplierName(), 70));
            x.writeEndElement();
            x.writeStartElement("CdtrAcct");
            x.writeStartElement("Id");
            text(x, "IBAN", invoice.getSupplierIban());
            x.writeEndElement();
            x.writeEndElement();
            x.writeStartElement("RmtInf");
            String reference = invoice.getPaymentReference();
            if (reference != null) {
                // Finnish reference numbers and RF references go as a structured creditor reference.
                x.writeStartElement("Strd");
                x.writeStartElement("CdtrRefInf");
                x.writeStartElement("Tp");
                x.writeStartElement("CdOrPrtry");
                text(x, "Cd", "SCOR");
                x.writeEndElement();
                x.writeEndElement();
                text(x, "Ref", reference);
                x.writeEndElement();
                x.writeEndElement();
            } else {
                text(x, "Ustrd", limit("Lasku " + (invoice.getInvoiceNumber() == null ? "" : invoice.getInvoiceNumber()), 140));
            }
            x.writeEndElement();
            x.writeEndElement();
        }
        x.writeEndElement();
        x.writeEndElement();
        x.writeEndElement();
        x.writeEndDocument();
        x.close();
        return out.toString();
    }

    // ---- checks shared with the purchase invoice form and the e-invoice import ----

    /** Any SEPA IBAN, checked with mod 97; null when empty. */
    public static String cleanIban(String value) {
        if (value == null || value.isBlank()) return null;
        String iban = cleanIbanOrNull(value);
        if (iban == null) throw new IllegalArgumentException("Toimittajan tilinumero (IBAN) ei kelpaa.");
        return iban;
    }

    public static String cleanBic(String value) {
        if (value == null || value.isBlank()) return null;
        String bic = cleanBicOrNull(value);
        if (bic == null) throw new IllegalArgumentException("BIC ei kelpaa.");
        return bic;
    }

    /** A Finnish reference number (check digit 7-3-1) or an RF creditor reference. */
    public static String cleanReference(String value) {
        if (value == null || value.isBlank()) return null;
        String ref = value.replaceAll("\\s", "").toUpperCase(Locale.ROOT);
        if (ref.startsWith("RF")) {
            if (ref.matches("RF\\d{2}[A-Z0-9]{1,21}") && mod97(ref.substring(4) + ref.substring(0, 4))) return ref;
            throw new IllegalArgumentException("RF-viite ei kelpaa.");
        }
        if (!ref.matches("\\d{4,20}") || !finnishReferenceOk(ref)) throw new IllegalArgumentException("Viitenumero ei kelpaa.");
        return ref.replaceFirst("^0+(?=\\d{4})", "");
    }

    static String cleanIbanOrNull(String value) {
        if (value == null) return null;
        String iban = value.replaceAll("\\s", "").toUpperCase(Locale.ROOT);
        if (!iban.matches("[A-Z]{2}\\d{2}[A-Z0-9]{11,30}")) return null;
        return mod97(iban.substring(4) + iban.substring(0, 4)) ? iban : null;
    }

    static String cleanBicOrNull(String value) {
        if (value == null) return null;
        String bic = value.replaceAll("\\s", "").toUpperCase(Locale.ROOT);
        return bic.matches("[A-Z]{6}[A-Z0-9]{2}([A-Z0-9]{3})?") ? bic : null;
    }

    private static boolean mod97(String rearranged) {
        StringBuilder digits = new StringBuilder();
        for (char c : rearranged.toCharArray()) digits.append(Character.isLetter(c) ? String.valueOf(c - 'A' + 10) : String.valueOf(c));
        return new BigInteger(digits.toString()).mod(BigInteger.valueOf(97)).intValue() == 1;
    }

    private static boolean finnishReferenceOk(String ref) {
        int[] weights = {7, 3, 1};
        int sum = 0;
        String body = ref.substring(0, ref.length() - 1);
        for (int i = 0; i < body.length(); i++) sum += (body.charAt(body.length() - 1 - i) - '0') * weights[i % 3];
        int check = (10 - sum % 10) % 10;
        return check == ref.charAt(ref.length() - 1) - '0';
    }

    private PurchaseInvoice invoice(Long tenantId, Long id) {
        return invoices.findById(id).filter((i) -> i.getTenant() != null && i.getTenant().getId().equals(tenantId))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ostolaskua ei löydy."));
    }

    private static void text(XMLStreamWriter x, String name, String value) throws XMLStreamException {
        x.writeStartElement(name);
        x.writeCharacters(value == null ? "" : value);
        x.writeEndElement();
    }

    private static String limit(String value, int max) {
        String v = value == null ? "" : value.strip();
        return v.length() > max ? v.substring(0, max) : v;
    }

    private static String name(User user) {
        return ((user.getFirstName() == null ? "" : user.getFirstName()) + " " + (user.getLastName() == null ? "" : user.getLastName())).strip();
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
