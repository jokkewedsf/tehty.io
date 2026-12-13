package com.erp.backend.integrations;

import java.util.List;

/**
 * The systems Kenttä connects to. Every one of them reads and writes Finvoice, the Finnish
 * e-invoice format, so invoices move by file today. A live API connection is added per system once
 * the vendor's partner agreement and test credentials are in place; until then API mode only stores
 * the credentials (encrypted) and says what is missing.
 */
public enum Provider {
    PROCOUNTOR("Procountor", Kind.ACCOUNTING, "Myyntilaskut ja ostolaskut Procountoriin Finvoice-aineistona.",
        List.of("Myyntilaskut", "Ostolaskut"), "Procountorin kumppanisopimus ja testiympäristön tunnukset"),
    NETVISOR("Netvisor", Kind.ACCOUNTING, "Myyntilaskut ja ostolaskut Netvisoriin Finvoice-aineistona.",
        List.of("Myyntilaskut", "Ostolaskut"), "Visma Netvisorin integraattorisopimus ja testiympäristön tunnukset"),
    FENNOA("Fennoa", Kind.ACCOUNTING, "Myyntilaskut ja ostolaskut Fennoaan Finvoice-aineistona.",
        List.of("Myyntilaskut", "Ostolaskut"), "Fennoan rajapintatunnukset ja testiympäristö"),
    EASOR("Easor", Kind.ACCOUNTING, "Myyntilaskut ja ostolaskut Easoriin Finvoice-aineistona.",
        List.of("Myyntilaskut", "Ostolaskut"), "Easorin rajapintakuvaus ja testitunnukset"),
    FIVALDI("Visma Fivaldi", Kind.ACCOUNTING, "Myyntilaskut ja ostolaskut Fivaldiin Finvoice-aineistona.",
        List.of("Myyntilaskut", "Ostolaskut"), "Visman kumppanisopimus ja Fivaldin testiympäristön tunnukset"),
    MAVENTA("Maventa", Kind.EINVOICE, "Verkkolaskuoperaattori: myyntilaskut lähtevät verkkolaskuina ja ostolaskut tulevat Kenttään.",
        List.of("Laskut (verkkolaskut)", "Ostolaskut"), "Maventan rajapintatunnukset (yritystunnus ja ohjelmistotoimittajan avain)");

    public enum Kind { ACCOUNTING, EINVOICE }

    private final String label;
    private final Kind kind;
    private final String description;
    private final List<String> transfers;
    private final String apiNeeds;

    Provider(String label, Kind kind, String description, List<String> transfers, String apiNeeds) {
        this.label = label;
        this.kind = kind;
        this.description = description;
        this.transfers = transfers;
        this.apiNeeds = apiNeeds;
    }

    public String label() { return label; }
    public Kind kind() { return kind; }
    public String description() { return description; }
    public List<String> transfers() { return transfers; }
    public String apiNeeds() { return apiNeeds; }

    public static Provider parse(String value) {
        try {
            return Provider.valueOf(value.toUpperCase(java.util.Locale.ROOT));
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Tuntematon järjestelmä");
        }
    }
}
