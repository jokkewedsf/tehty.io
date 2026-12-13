package com.erp.backend.integrations;

import java.util.List;

/**
 * The systems Kenttä connects to. Every one of them reads and writes Finvoice, the Finnish
 * e-invoice format, so invoices move by file today. A live API connection is added per system once
 * the vendor's partner agreement and test credentials are in place; until then API mode only stores
 * the credentials (encrypted) and says what is missing.
 */
public enum Provider {
    PROCOUNTOR("Procountor", Kind.ACCOUNTING, "Myyntilaskut ja ostolaskut Procountoriin Finvoice-aineistona, palkka-aineisto Procountor Palkkoihin.",
        List.of("Myyntilaskut", "Ostolaskut", "Palkka-aineisto"), "Procountorin kumppanisopimus ja testiympäristön tunnukset", true, true, true),
    NETVISOR("Visma Netvisor", Kind.ACCOUNTING, "Myyntilaskut ja ostolaskut Netvisoriin Finvoice-aineistona.",
        List.of("Myyntilaskut", "Ostolaskut"), "Visma Netvisorin integraattorisopimus ja testiympäristön tunnukset", true, true, false),
    FENNOA("Fennoa", Kind.ACCOUNTING, "Myyntilaskut ja ostolaskut Fennoaan Finvoice-aineistona.",
        List.of("Myyntilaskut", "Ostolaskut"), "Fennoan rajapintatunnukset ja testiympäristö", true, true, false),
    EASOR("Easor", Kind.ACCOUNTING, "Myyntilaskut ja ostolaskut Easoriin Finvoice-aineistona.",
        List.of("Myyntilaskut", "Ostolaskut"), "Easorin rajapintakuvaus ja testitunnukset", true, true, false),
    FIVALDI("Visma Fivaldi", Kind.ACCOUNTING, "Myyntilaskut ja ostolaskut Fivaldiin Finvoice-aineistona.",
        List.of("Myyntilaskut", "Ostolaskut"), "Visman kumppanisopimus ja Fivaldin testiympäristön tunnukset", true, true, false),
    VISMA_NOVA("Visma Nova", Kind.ACCOUNTING, "Myyntilaskut ja ostolaskut Visma Novaan Finvoice-aineistona.",
        List.of("Myyntilaskut", "Ostolaskut"), "Visman kumppanisopimus ja Novan testiympäristön tunnukset", true, true, false),
    TALENOM("Talenom", Kind.ACCOUNTING, "Myyntilaskut ja ostolaskut Talenomille Finvoice-aineistona, palkka-aineisto Talenomin palkanlaskentaan.",
        List.of("Myyntilaskut", "Ostolaskut", "Palkka-aineisto"), "Talenomin kumppanuussopimus ja testitunnukset", true, true, true),
    HEEROS("Heeros Venda", Kind.ACCOUNTING, "Myyntilaskut Heeros Vendaan Finvoice-aineistona.",
        List.of("Myyntilaskut"), "Heerosin rajapintatunnukset ja testiympäristö", true, false, false),
    MAVENTA("Maventa", Kind.EINVOICE, "Verkkolaskuoperaattori: myyntilaskut lähtevät verkkolaskuina ja ostolaskut tulevat Kenttään.",
        List.of("Laskut (verkkolaskut)", "Ostolaskut"), "Maventan rajapintatunnukset (yritystunnus ja ohjelmistotoimittajan avain)", true, true, false),
    ROPO("Ropo Capital", Kind.EINVOICE, "Laskutus- ja perintäpalvelu: myyntilaskut Ropolle lähetettäviksi ja perittäviksi Finvoice-aineistona.",
        List.of("Myyntilaskut"), "Ropo Capitalin sopimus ja rajapintatunnukset", true, false, false),
    MEPCO("Mepco", Kind.PAYROLL, "Palkanlaskenta: hyväksytyt tunnit palkka-aineistona Mepcoon.",
        List.of("Palkka-aineisto"), "Mepcon rajapintakuvaus ja testitunnukset", false, false, true),
    TIKON("Tikon", Kind.PAYROLL, "Palkanlaskenta: hyväksytyt tunnit palkka-aineistona Tikoniin.",
        List.of("Palkka-aineisto"), "Finagon (Tikon) kumppanisopimus ja testitunnukset", false, false, true);

    public enum Kind { ACCOUNTING, EINVOICE, PAYROLL }

    private final String label;
    private final Kind kind;
    private final String description;
    private final List<String> transfers;
    private final String apiNeeds;
    private final boolean salesInvoices;
    private final boolean purchaseInvoices;
    private final boolean payroll;

    Provider(String label, Kind kind, String description, List<String> transfers, String apiNeeds, boolean salesInvoices, boolean purchaseInvoices,
             boolean payroll) {
        this.salesInvoices = salesInvoices;
        this.purchaseInvoices = purchaseInvoices;
        this.payroll = payroll;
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
    public boolean salesInvoices() { return salesInvoices; }
    public boolean purchaseInvoices() { return purchaseInvoices; }
    public boolean payroll() { return payroll; }

    public static Provider parse(String value) {
        try {
            return Provider.valueOf(value.toUpperCase(java.util.Locale.ROOT));
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Tuntematon järjestelmä");
        }
    }
}
