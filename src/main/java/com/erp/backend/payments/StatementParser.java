package com.erp.backend.payments;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Reads incoming payments from the files Finnish banks give: ISO 20022 account statements and
 * notifications (camt.053 / camt.054) and the older reference payment file (viitesiirto, KTL).
 * Only credits (money in) are returned. Nothing here touches the database.
 */
public final class StatementParser {

    private StatementParser() {
    }

    /** One incoming payment. archiveId is the bank's own id for it, used to ignore repeats. */
    public record Payment(String archiveId, LocalDate bookingDate, BigDecimal amount, String reference, String payerName) {
    }

    public static List<Payment> parse(byte[] file) {
        String head = new String(file, 0, Math.min(file.length, 400), StandardCharsets.ISO_8859_1).stripLeading();
        if (head.startsWith("<") || head.startsWith("﻿<") || head.startsWith("ï»¿<")) return camt(file);
        return ktl(file);
    }

    // ---- ISO 20022 camt.053 / camt.054 ------------------------------------------------------

    static List<Payment> camt(byte[] file) {
        Document doc;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            // Bank files never need external entities or a DTD; refusing them blocks XXE.
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            doc = factory.newDocumentBuilder().parse(new ByteArrayInputStream(file));
        } catch (Exception e) {
            throw new IllegalArgumentException("Tiedostoa ei voitu lukea tiliotteena (XML): " + e.getMessage());
        }
        String root = doc.getDocumentElement().getLocalName();
        if (!"Document".equals(root)) throw new IllegalArgumentException("Tiedosto ei ole ISO 20022 -tiliote (camt.053 tai camt.054).");
        List<Payment> out = new ArrayList<>();
        NodeList entries = doc.getElementsByTagNameNS("*", "Ntry");
        for (int i = 0; i < entries.getLength(); i++) {
            Element entry = (Element) entries.item(i);
            if (!"CRDT".equals(text(child(entry, "CdtDbtInd")))) continue;
            if ("true".equalsIgnoreCase(text(child(entry, "RvslInd")))) continue;
            Element status = child(entry, "Sts");
            String st = status == null ? null : (child(status, "Cd") != null ? text(child(status, "Cd")) : text(status));
            if (st != null && !st.isBlank() && !"BOOK".equals(st)) continue;
            LocalDate booked = date(child(entry, "BookgDt"));
            if (booked == null) booked = date(child(entry, "ValDt"));
            if (booked == null) booked = LocalDate.now();
            String entryRef = text(child(entry, "AcctSvcrRef"));
            BigDecimal entryAmount = amount(child(entry, "Amt"));
            List<Element> details = new ArrayList<>();
            for (Element dtls : children(entry, "NtryDtls")) details.addAll(children(dtls, "TxDtls"));
            if (details.isEmpty()) {
                out.add(new Payment(archive(entryRef, booked, entryAmount, null, i), booked, entryAmount, null, null));
                continue;
            }
            for (int d = 0; d < details.size(); d++) {
                Element tx = details.get(d);
                BigDecimal amount = details.size() == 1 ? entryAmount : txAmount(tx);
                if (amount == null) amount = entryAmount;
                String reference = firstText(tx, "RmtInf", "Strd", "CdtrRefInf", "Ref");
                String payer = firstText(tx, "RltdPties", "Dbtr", "Nm");
                if (payer == null) payer = firstText(tx, "RltdPties", "Dbtr", "Pty", "Nm");
                String txRef = firstText(tx, "Refs", "AcctSvcrRef");
                String id = txRef != null ? txRef : details.size() == 1 ? entryRef : (entryRef == null ? null : entryRef + "-" + (d + 1));
                out.add(new Payment(archive(id, booked, amount, reference, i * 1000 + d), booked, amount, reference, payer));
            }
        }
        return out;
    }

    private static BigDecimal txAmount(Element tx) {
        Element amtDtls = child(tx, "AmtDtls");
        if (amtDtls != null) {
            for (String kind : new String[] {"TxAmt", "InstdAmt"}) {
                Element k = child(amtDtls, kind);
                if (k != null && child(k, "Amt") != null) return amount(child(k, "Amt"));
            }
        }
        return amount(child(tx, "Amt"));
    }

    private static String archive(String id, LocalDate booked, BigDecimal amount, String reference, int index) {
        if (id != null && !id.isBlank()) return id.trim();
        // Without the bank's id, the same file still gives the same ids on a second import.
        return "camt-" + booked + "-" + amount + "-" + (reference == null ? "" : reference) + "-" + index;
    }

    private static LocalDate date(Element holder) {
        if (holder == null) return null;
        String d = text(child(holder, "Dt"));
        if (d == null) d = text(child(holder, "DtTm"));
        if (d == null || d.length() < 10) return null;
        return LocalDate.parse(d.substring(0, 10));
    }

    private static BigDecimal amount(Element amt) {
        String t = text(amt);
        return t == null ? null : new BigDecimal(t.trim());
    }

    private static String firstText(Element from, String... path) {
        Element at = from;
        for (String name : path) {
            at = child(at, name);
            if (at == null) return null;
        }
        String t = text(at);
        return t == null || t.isBlank() ? null : t.trim();
    }

    private static Element child(Element parent, String name) {
        if (parent == null) return null;
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && name.equals(e.getLocalName())) return e;
        }
        return null;
    }

    private static List<Element> children(Element parent, String name) {
        List<Element> out = new ArrayList<>();
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && name.equals(e.getLocalName())) out.add(e);
        }
        return out;
    }

    private static String text(Element e) {
        return e == null ? null : e.getTextContent();
    }

    // ---- Reference payment file (viitesiirto / KTL) ------------------------------------------

    private static final DateTimeFormatter YYMMDD = DateTimeFormatter.ofPattern("yyMMdd", Locale.ROOT);

    /**
     * Fixed-width 90-character records. Record 3 (and 5) is a reference payment:
     * 2–15 account, 16–21 booking date, 22–27 payment date, 28–43 archive id, 44–63 reference,
     * 64–75 payer, 76 currency (1 = euro), 78–87 amount in cents, 88 correction (1 = reversal).
     */
    static List<Payment> ktl(byte[] file) {
        Charset charset = StandardCharsets.ISO_8859_1;
        String[] lines = new String(file, charset).split("\r?\n");
        List<Payment> out = new ArrayList<>();
        boolean any = false;
        for (String raw : lines) {
            String line = raw.stripTrailing();
            if (line.isEmpty()) continue;
            char type = line.charAt(0);
            if (type == '0' || type == '9') { any = true; continue; }
            if (type != '3' && type != '5') continue;
            any = true;
            if (line.length() < 87) throw new IllegalArgumentException("Viitesiirtotiedoston rivi on liian lyhyt: " + line.length() + " merkkiä");
            LocalDate booked = LocalDate.parse(line.substring(15, 21), YYMMDD);
            String archiveId = line.substring(27, 43).trim();
            String reference = line.substring(43, 63).trim().replaceFirst("^0+", "");
            String payer = line.substring(63, 75).trim();
            if (line.charAt(75) != '1') throw new IllegalArgumentException("Viitesiirrossa on muu kuin euromääräinen maksu.");
            BigDecimal amount = new BigDecimal(line.substring(77, 87).trim()).movePointLeft(2);
            boolean correction = line.length() > 87 && line.charAt(87) == '1';
            if (correction) amount = amount.negate();
            out.add(new Payment(archiveId.isEmpty() ? "ktl-" + booked + "-" + reference + "-" + amount + "-" + out.size() : archiveId,
                booked, amount, reference.isEmpty() ? null : reference, payer.isEmpty() ? null : payer));
        }
        if (!any) throw new IllegalArgumentException("Tiedostoa ei tunnistettu. Tuo pankin tiliote (camt.053 / camt.054, XML) tai viitesiirtotiedosto.");
        return out;
    }

    /** "RF18 1234 5…" or "00000 12345" → the plain Finnish reference digits, for matching. */
    public static String normalise(String reference) {
        if (reference == null) return null;
        String r = reference.replaceAll("\\s", "").toUpperCase(Locale.ROOT);
        if (r.startsWith("RF") && r.length() > 4) r = r.substring(4);
        r = r.replaceFirst("^0+", "");
        return r.isEmpty() ? null : r;
    }
}
