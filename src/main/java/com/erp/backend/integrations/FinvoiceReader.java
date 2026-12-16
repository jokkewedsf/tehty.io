package com.erp.backend.integrations;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Reads a supplier's Finvoice e-invoice into the fields of a purchase invoice. External entities and
 * DOCTYPEs are refused, so a crafted file cannot read the server's files.
 */
public final class FinvoiceReader {

    public record Row(String name, BigDecimal quantity, String unit, BigDecimal unitPrice, BigDecimal net) {
    }

    public record Read(String supplierName, String supplierBusinessId, String invoiceNumber, LocalDate invoiceDate, LocalDate dueDate,
                       BigDecimal netAmount, BigDecimal vatAmount, BigDecimal totalAmount, boolean reverseCharge, String orderNumber,
                       String reference, List<Row> rows, String iban, String bic) {
    }

    public static final class Invalid extends RuntimeException {
        public Invalid(String message) {
            super(message);
        }
    }

    private FinvoiceReader() {
    }

    public static Read read(byte[] xml) {
        Document doc;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            var builder = factory.newDocumentBuilder();
            builder.setErrorHandler(null);
            doc = builder.parse(new ByteArrayInputStream(xml));
        } catch (Exception e) {
            throw new Invalid("Tiedosto ei ole luettava Finvoice-lasku.");
        }
        Element root = doc.getDocumentElement();
        if (!"Finvoice".equals(root.getLocalName() == null ? root.getNodeName() : root.getLocalName())) {
            throw new Invalid("Tiedosto ei ole Finvoice-lasku.");
        }
        String number = first(root, "InvoiceNumber");
        if (number == null) throw new Invalid("Laskulta puuttuu laskunumero.");
        BigDecimal net = amount(first(root, "InvoiceTotalVatExcludedAmount"));
        BigDecimal vat = amount(first(root, "InvoiceTotalVatAmount"));
        BigDecimal total = amount(first(root, "InvoiceTotalVatIncludedAmount"));
        if (net == null && total != null && vat != null) net = total.subtract(vat);
        if (net == null) throw new Invalid("Laskulta puuttuu veroton summa.");
        if (vat == null) vat = total == null ? BigDecimal.ZERO : total.subtract(net);
        String freeText = String.valueOf(first(root, "InvoiceFreeText")) + " " + String.valueOf(first(root, "RowFreeText"));
        boolean reverse = vat.signum() == 0 && (freeText.toLowerCase().contains("käännetty") || freeText.contains("AVL 8 c"));
        List<Row> rows = new ArrayList<>();
        NodeList rowNodes = root.getElementsByTagName("InvoiceRow");
        for (int i = 0; i < rowNodes.getLength(); i++) {
            Element row = (Element) rowNodes.item(i);
            Element quantity = firstElement(row, "DeliveredQuantity");
            rows.add(new Row(first(row, "ArticleName"), quantity == null ? null : amount(quantity.getTextContent()),
                quantity == null ? null : blankToNull(quantity.getAttribute("QuantityUnitCode")), amount(first(row, "UnitPriceAmount")),
                amount(first(row, "RowVatExcludedAmount"))));
        }
        String order = first(root, "OrderIdentifier");
        if (order == null) order = first(root, "BuyerReferenceIdentifier");
        return new Read(first(root, "SellerOrganisationName"), first(root, "SellerPartyIdentifier"), number,
            date(first(root, "InvoiceDate")), date(first(root, "InvoiceDueDate")), net, vat, total, reverse, order,
            first(root, "EpiRemittanceInfoIdentifier"), rows,
            first(root, "EpiAccountID") != null ? first(root, "EpiAccountID") : first(root, "SellerAccountID"),
            first(root, "EpiBfiIdentifier") != null ? first(root, "EpiBfiIdentifier") : first(root, "SellerBic"));
    }

    private static String first(Element parent, String name) {
        Element element = firstElement(parent, name);
        return element == null ? null : blankToNull(element.getTextContent());
    }

    private static Element firstElement(Element parent, String name) {
        NodeList nodes = parent.getElementsByTagName(name);
        for (int i = 0; i < nodes.getLength(); i++) {
            Node node = nodes.item(i);
            if (node instanceof Element element) return element;
        }
        return null;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    static BigDecimal amount(String value) {
        if (value == null) return null;
        try {
            return new BigDecimal(value.replace(" ", "").replace(',', '.'));
        } catch (NumberFormatException e) {
            throw new Invalid("Summa \"" + value + "\" ei ole luku.");
        }
    }

    static LocalDate date(String value) {
        if (value == null) return null;
        try {
            return LocalDate.parse(value.strip(), DateTimeFormatter.BASIC_ISO_DATE);
        } catch (RuntimeException e) {
            throw new Invalid("Päivämäärä \"" + value + "\" ei ole muotoa VVVVKKPP.");
        }
    }
}
