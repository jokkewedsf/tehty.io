package com.erp.backend.integrations;

import java.io.StringWriter;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;

import com.erp.backend.entities.Customer;
import com.erp.backend.entities.Invoice;
import com.erp.backend.entities.InvoiceLine;

/**
 * A sales invoice as a Finvoice 3.0 message: the format Finnish banks, e-invoice operators (such as
 * Maventa) and accounting systems (Procountor, Netvisor, Fennoa, Easor, Fivaldi) read. Amounts use
 * the decimal comma and dates CCYYMMDD as Finvoice requires; VAT is 25.5 % on every row.
 */
public final class FinvoiceWriter {

    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;
    private static final Pattern ADDRESS = Pattern.compile("^(.*?),?\\s*(\\d{5})\\s+(.+)$");
    static final BigDecimal VAT_RATE = new BigDecimal("25.5");

    private FinvoiceWriter() {
    }

    public static String write(Invoice invoice) {
        try {
            StringWriter out = new StringWriter();
            XMLStreamWriter x = XMLOutputFactory.newInstance().createXMLStreamWriter(out);
            x.writeStartDocument("UTF-8", "1.0");
            x.writeStartElement("Finvoice");
            x.writeAttribute("Version", "3.0");
            x.writeAttribute("xmlns:xsi", "http://www.w3.org/2001/XMLSchema-instance");
            x.writeAttribute("xsi:noNamespaceSchemaLocation", "Finvoice3.0.xsd");

            Customer buyer = invoice.getCustomer();
            x.writeStartElement("MessageTransmissionDetails");
            x.writeStartElement("MessageSenderDetails");
            text(x, "FromIdentifier", ovt(invoice.getSellerBusinessId()));
            text(x, "FromIntermediator", invoice.getSellerBic());
            x.writeEndElement();
            x.writeStartElement("MessageReceiverDetails");
            text(x, "ToIdentifier", buyer != null && buyer.getEinvoiceAddress() != null ? buyer.getEinvoiceAddress() : ovt(buyer == null ? null : buyer.getBusinessId()));
            text(x, "ToIntermediator", buyer == null ? null : buyer.getEinvoiceOperator());
            x.writeEndElement();
            x.writeStartElement("MessageDetails");
            text(x, "MessageIdentifier", invoice.getNumber());
            text(x, "MessageTimeStamp", OffsetDateTime.now(ZoneId.of("Europe/Helsinki")).withNano(0).toString());
            x.writeEndElement();
            x.writeEndElement();

            x.writeStartElement("SellerPartyDetails");
            text(x, "SellerPartyIdentifier", invoice.getSellerBusinessId());
            text(x, "SellerOrganisationName", invoice.getSellerName());
            text(x, "SellerOrganisationTaxCode", vatNumber(invoice.getSellerBusinessId()));
            address(x, "Seller", invoice.getSellerAddress());
            x.writeEndElement();
            if (invoice.getSellerIban() != null) {
                x.writeStartElement("SellerInformationDetails");
                text(x, "SellerPhoneNumberIdentifier", invoice.getSellerPhone());
                text(x, "SellerCommonEmailaddressIdentifier", invoice.getSellerEmail());
                x.writeStartElement("SellerAccountDetails");
                x.writeStartElement("SellerAccountID");
                x.writeAttribute("IdentificationSchemeName", "IBAN");
                x.writeCharacters(invoice.getSellerIban().replace(" ", ""));
                x.writeEndElement();
                if (invoice.getSellerBic() != null) {
                    x.writeStartElement("SellerBic");
                    x.writeAttribute("IdentificationSchemeName", "BIC");
                    x.writeCharacters(invoice.getSellerBic());
                    x.writeEndElement();
                }
                x.writeEndElement();
                x.writeEndElement();
            }

            x.writeStartElement("BuyerPartyDetails");
            text(x, "BuyerPartyIdentifier", buyer == null ? null : buyer.getBusinessId());
            text(x, "BuyerOrganisationName", buyer == null ? "Asiakas" : buyer.getName());
            address(x, "Buyer", buyer == null ? null : buyer.getAddress());
            x.writeEndElement();

            x.writeStartElement("InvoiceDetails");
            text(x, "InvoiceTypeCode", "INV01");
            text(x, "InvoiceTypeText", "LASKU");
            text(x, "OriginCode", "Original");
            text(x, "InvoiceNumber", invoice.getNumber());
            date(x, "InvoiceDate", invoice.getIssueDate());
            text(x, "SellerReferenceIdentifier", invoice.getProject() == null ? null : invoice.getProject().getCode());
            text(x, "OrderIdentifier", invoice.getBuyerReference());
            amount(x, "InvoiceTotalVatExcludedAmount", invoice.getSubtotal());
            amount(x, "InvoiceTotalVatAmount", invoice.getVat());
            amount(x, "InvoiceTotalVatIncludedAmount", invoice.getTotal());
            boolean reverse = "REVERSE_CHARGE".equals(invoice.getVatMode());
            BigDecimal rate = reverse ? BigDecimal.ZERO : VAT_RATE;
            x.writeStartElement("VatSpecificationDetails");
            amount(x, "VatBaseAmount", invoice.getSubtotal());
            text(x, "VatRatePercent", number(rate, 1));
            if (reverse) text(x, "VatCode", "AE");
            amount(x, "VatRateAmount", invoice.getVat());
            if (reverse) text(x, "VatFreeText", "Rakentamispalvelujen käännetty verovelvollisuus, AVL 8 c §");
            x.writeEndElement();
            x.writeStartElement("PaymentTermsDetails");
            text(x, "PaymentTermsFreeText", invoice.getPaymentTerms());
            date(x, "InvoiceDueDate", invoice.getDueDate());
            x.writeEndElement();
            x.writeEndElement();

            for (InvoiceLine line : invoice.getLines()) {
                x.writeStartElement("InvoiceRow");
                if (line.getKind() == com.erp.backend.enums.InvoiceLineKind.COMMENT) {
                    text(x, "RowFreeText", line.getDescription());
                    x.writeEndElement();
                    continue;
                }
                text(x, "ArticleIdentifier", line.getProductCode());
                text(x, "ArticleName", line.getDescription());
                if (line.getQuantity() != null) {
                    x.writeStartElement("DeliveredQuantity");
                    x.writeAttribute("QuantityUnitCode", line.getUnit() == null ? "kpl" : line.getUnit());
                    x.writeCharacters(number(line.getQuantity(), 2));
                    x.writeEndElement();
                }
                amount(x, "UnitPriceAmount", line.getUnitPrice());
                if (line.getDiscountPercent() != null) text(x, "RowDiscountPercent", number(line.getDiscountPercent(), 2));
                text(x, "RowVatRatePercent", number(rate, 1));
                if (reverse) text(x, "RowVatCode", "AE");
                BigDecimal net = line.getAmount() == null ? BigDecimal.ZERO : line.getAmount();
                BigDecimal vat = net.multiply(rate).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
                amount(x, "RowVatAmount", vat);
                amount(x, "RowVatExcludedAmount", net);
                amount(x, "RowAmount", net.add(vat));
                x.writeEndElement();
            }

            x.writeStartElement("EpiDetails");
            x.writeStartElement("EpiIdentificationDetails");
            date(x, "EpiDate", invoice.getIssueDate());
            text(x, "EpiReference", invoice.getNumber());
            x.writeEndElement();
            x.writeStartElement("EpiPartyDetails");
            x.writeStartElement("EpiBfiPartyDetails");
            if (invoice.getSellerBic() != null) {
                x.writeStartElement("EpiBfiIdentifier");
                x.writeAttribute("IdentificationSchemeName", "BIC");
                x.writeCharacters(invoice.getSellerBic());
                x.writeEndElement();
            }
            x.writeEndElement();
            x.writeStartElement("EpiBeneficiaryPartyDetails");
            text(x, "EpiNameAddressDetails", invoice.getSellerName());
            text(x, "EpiBei", invoice.getSellerBusinessId());
            if (invoice.getSellerIban() != null) {
                x.writeStartElement("EpiAccountID");
                x.writeAttribute("IdentificationSchemeName", "IBAN");
                x.writeCharacters(invoice.getSellerIban().replace(" ", ""));
                x.writeEndElement();
            }
            x.writeEndElement();
            x.writeEndElement();
            x.writeStartElement("EpiPaymentInstructionDetails");
            if (invoice.getReferenceNumber() != null) {
                x.writeStartElement("EpiRemittanceInfoIdentifier");
                x.writeAttribute("IdentificationSchemeName", "SPY");
                x.writeCharacters(invoice.getReferenceNumber().replace(" ", ""));
                x.writeEndElement();
            }
            amount(x, "EpiInstructedAmount", invoice.getTotal());
            x.writeStartElement("EpiCharge");
            x.writeAttribute("ChargeOption", "SLEV");
            x.writeCharacters("SLEV");
            x.writeEndElement();
            date(x, "EpiDateOptionDate", invoice.getDueDate());
            x.writeEndElement();
            x.writeEndElement();

            x.writeEndElement();
            x.writeEndDocument();
            x.close();
            return out.toString();
        } catch (XMLStreamException e) {
            throw new IllegalStateException("Finvoice could not be written", e);
        }
    }

    /** OVT code (0037 + business ID without the dash), the usual default e-invoice address of a company. */
    static String ovt(String businessId) {
        return businessId == null ? null : "0037" + businessId.replace("-", "");
    }

    static String vatNumber(String businessId) {
        return businessId == null ? null : "FI" + businessId.replace("-", "");
    }

    private static void address(XMLStreamWriter x, String party, String address) throws XMLStreamException {
        if (address == null || address.isBlank()) return;
        Matcher m = ADDRESS.matcher(address.strip());
        x.writeStartElement(party + "PostalAddressDetails");
        if (m.matches()) {
            text(x, party + "StreetName", m.group(1).strip());
            text(x, party + "TownName", m.group(3).strip());
            text(x, party + "PostCodeIdentifier", m.group(2));
        } else {
            text(x, party + "StreetName", address.strip());
        }
        text(x, "CountryCode", "FI");
        x.writeEndElement();
    }

    private static void text(XMLStreamWriter x, String name, String value) throws XMLStreamException {
        if (value == null || value.isBlank()) return;
        x.writeStartElement(name);
        x.writeCharacters(value.length() > 512 ? value.substring(0, 512) : value);
        x.writeEndElement();
    }

    private static void date(XMLStreamWriter x, String name, LocalDate value) throws XMLStreamException {
        if (value == null) return;
        x.writeStartElement(name);
        x.writeAttribute("Format", "CCYYMMDD");
        x.writeCharacters(value.format(DAY));
        x.writeEndElement();
    }

    private static void amount(XMLStreamWriter x, String name, BigDecimal value) throws XMLStreamException {
        if (value == null) return;
        x.writeStartElement(name);
        x.writeAttribute("AmountCurrencyIdentifier", "EUR");
        x.writeCharacters(number(value, 2));
        x.writeEndElement();
    }

    static String number(BigDecimal value, int scale) {
        return value.setScale(scale, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }
}
