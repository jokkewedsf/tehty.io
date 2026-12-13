package com.erp.backend.imports;

import java.util.List;

/**
 * What can be imported, and each kind's fields with the column names they are recognised by.
 * Customers are matched to existing ones by business ID, otherwise by name; materials by product
 * code (SKU), so importing a supplier's new price list updates prices instead of adding duplicates.
 */
public enum ImportKind {
    CUSTOMERS("Asiakkaat", List.of(
        new Field("name", "Nimi", true, List.of("nimi", "asiakas", "asiakkaan nimi", "yritys", "yrityksen nimi", "name", "customer", "company", "namn", "kund")),
        new Field("type", "Asiakastyyppi", false, List.of("tyyppi", "asiakastyyppi", "type", "customer type", "typ")),
        new Field("businessId", "Y-tunnus", false, List.of("y tunnus", "ytunnus", "y tun", "business id", "vat id", "fo nummer", "organisationsnummer", "ly tunnus")),
        new Field("email", "Sähköposti", false, List.of("sähköposti", "sahkoposti", "email", "e mail", "s posti", "e post", "epost")),
        new Field("phone", "Puhelin", false, List.of("puhelin", "puh", "puhelinnumero", "matkapuhelin", "gsm", "phone", "mobile", "telefon")),
        new Field("address", "Osoite", false, List.of("osoite", "katuosoite", "lähiosoite", "postiosoite", "address", "street", "adress", "gatuadress")),
        new Field("postalCode", "Postinumero", false, List.of("postinumero", "postinro", "postal code", "zip", "postnummer")),
        new Field("city", "Postitoimipaikka", false, List.of("postitoimipaikka", "kaupunki", "kunta", "paikkakunta", "city", "town", "ort", "stad")),
        new Field("website", "Verkkosivut", false, List.of("verkkosivut", "www", "kotisivu", "website", "web", "url")),
        new Field("notes", "Lisätiedot", false, List.of("lisätiedot", "huomiot", "kuvaus", "muistiinpanot", "notes", "description", "anteckningar"))
    )),
    MATERIALS("Materiaalit ja hinnasto", List.of(
        new Field("sku", "Tuotekoodi", true, List.of("tuotekoodi", "koodi", "tuotenumero", "tuotenro", "nimike", "nimikekoodi", "sku", "product code", "item", "item code", "lvi numero", "sähkönumero", "sahkonumero", "ean", "artikel", "artikelnummer")),
        new Field("name", "Nimi", true, List.of("nimi", "tuote", "tuotenimi", "nimitys", "kuvaus", "name", "product", "description", "benämning", "namn")),
        new Field("category", "Tuoteryhmä", false, List.of("tuoteryhmä", "ryhmä", "kategoria", "luokka", "category", "group", "produktgrupp")),
        new Field("supplier", "Toimittaja", false, List.of("toimittaja", "tukku", "valmistaja", "supplier", "vendor", "leverantör")),
        new Field("purchasePrice", "Ostohinta (alv 0)", false, List.of("ostohinta", "netto", "nettohinta", "hankintahinta", "sisäänostohinta", "purchase price", "cost", "net price", "inköpspris")),
        new Field("salesPrice", "Myyntihinta (alv 0)", false, List.of("myyntihinta", "hinta", "listahinta", "ovh", "bruttohinta", "sales price", "price", "list price", "försäljningspris", "pris")),
        new Field("vat", "ALV %", false, List.of("alv", "alv %", "alv prosentti", "vero", "vat", "vat %", "moms"))
    ));

    /** One importable field: key in the mapping, Finnish label, and the header names it matches. */
    public record Field(String key, String label, boolean required, List<String> synonyms) {
    }

    private final String label;
    private final List<Field> fields;

    ImportKind(String label, List<Field> fields) {
        this.label = label;
        this.fields = fields;
    }

    public String label() { return label; }

    public List<Field> fields() { return fields; }

    public Field field(String key) {
        return fields.stream().filter((f) -> f.key().equals(key)).findFirst().orElse(null);
    }

    /** The field a column header names, or null. Exact synonym first, then a synonym the header starts with. */
    public Field guess(String header) {
        String h = ImportFormats.normalizeHeader(header);
        if (h.isEmpty()) return null;
        for (Field f : fields) if (f.synonyms().contains(h) || ImportFormats.normalizeHeader(f.label()).equals(h)) return f;
        for (Field f : fields) for (String s : f.synonyms()) if (s.length() >= 3 && (h.startsWith(s + " ") || h.endsWith(" " + s))) return f;
        return null;
    }

    public static ImportKind parse(String value) {
        try {
            return ImportKind.valueOf(value.toUpperCase(java.util.Locale.ROOT));
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Tuntematon tuontityyppi");
        }
    }
}
