package com.erp.backend.tenancy;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Company addresses: {@code <slug>.tehty.io}. A slug is 3–40 characters of a–z, 0–9 and hyphens,
 * not starting or ending with a hyphen. Names are turned into slugs by dropping accents (ä→a, ö→o,
 * å→a) and the legal form (Oy, Ab, Ky, Tmi...).
 */
public final class CompanySlugs {

    public static final int MIN_LENGTH = 3;
    public static final int MAX_LENGTH = 40;

    private static final Pattern VALID = Pattern.compile("^[a-z0-9](?:[a-z0-9-]*[a-z0-9])?$");

    /** Names a company may not take: our own services and common technical names. */
    private static final Set<String> RESERVED = Set.of(
        "www", "app", "api", "admin", "administrator", "mail", "email", "smtp", "imap", "pop", "pop3", "mx",
        "ftp", "sftp", "ssh", "vpn", "ns", "ns1", "ns2", "dns", "webmail", "autodiscover", "autoconfig",
        "static", "assets", "cdn", "media", "files", "img", "images", "status", "health", "metrics",
        "help", "support", "docs", "blog", "news", "about", "contact", "legal", "privacy", "terms",
        "auth", "login", "logout", "signup", "register", "account", "accounts", "billing", "pay", "payments",
        "dashboard", "portal", "portaali", "kutsu", "lisatyo", "palaute", "reklamaatio", "yhdista", "platform", "system", "root", "superadmin",
        "demo", "test", "testing", "staging", "dev", "development", "prod", "production", "sandbox",
        "tehty", "kentta", "internal", "localhost", "null", "undefined");

    private CompanySlugs() {
    }

    /** A slug from a company name: "Putki & Lämpö Oy" becomes "putki-lampo". */
    public static String fromName(String name) {
        String slug = Normalizer.normalize(name == null ? "" : name, Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT)
            .replace('ß', 's').replace('æ', 'a').replace('ø', 'o')
            .replaceAll("\\b(oy|oyj|ab|abp|ky|tmi|ay|ltd|inc|gmbh)\\b", " ")
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("(^-+|-+$)", "");
        if (slug.length() > MAX_LENGTH) slug = slug.substring(0, MAX_LENGTH).replaceAll("-+$", "");
        if (slug.length() < MIN_LENGTH || isReserved(slug)) slug = (slug.isEmpty() ? "yritys" : slug + "-yritys");
        return slug;
    }

    /** Why a slug chosen by a person cannot be used, or null if its form is fine. */
    public static String problem(String slug) {
        if (slug == null || slug.length() < MIN_LENGTH) return "Osoitteessa on oltava vähintään " + MIN_LENGTH + " merkkiä";
        if (slug.length() > MAX_LENGTH) return "Osoitteessa voi olla enintään " + MAX_LENGTH + " merkkiä";
        if (!VALID.matcher(slug).matches()) return "Käytä vain pieniä kirjaimia a–z, numeroita ja väliviivoja";
        if (slug.contains("--")) return "Osoitteessa ei voi olla kahta väliviivaa peräkkäin";
        if (isReserved(slug)) return "Osoite on varattu";
        return null;
    }

    public static boolean isReserved(String slug) {
        return RESERVED.contains(slug);
    }

    /** Lowercases and trims what a person typed; accents are dropped as in names. */
    public static String normalize(String typed) {
        return Normalizer.normalize(typed == null ? "" : typed.trim(), Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT);
    }
}
