package com.erp.backend.imports;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.erp.backend.services.FinnishBusinessId;

/**
 * Reads values the way Finnish files write them: decimal comma and space as thousands separator
 * ("1 234,50 €"), VAT as "25,5 %" or "0,255", business IDs with or without the dash, phone numbers
 * starting with 0, and "Katu 1, 33100 Tampere" addresses. Each reader returns null for an empty
 * value and throws {@link Invalid} with a Finnish message when the value cannot be read.
 */
public final class ImportFormats {

    private static final Pattern POSTAL = Pattern.compile("^(.*?)[,\\s]+(\\d{5})\\s+(\\p{L}[\\p{L} .\\-]*)$");
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private ImportFormats() {
    }

    public static final class Invalid extends RuntimeException {
        public Invalid(String message) {
            super(message);
        }
    }

    static String text(String value) {
        if (value == null) return null;
        String trimmed = value.replace(' ', ' ').strip();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** "1 234,50", "1.234,50", "1234.5", "12,5 €", "-3" → BigDecimal. */
    static BigDecimal decimal(String raw) {
        String value = text(raw);
        if (value == null) return null;
        String cleaned = value.replace("€", "").replace("EUR", "").replace("eur", "").replace(" ", "").replace(" ", "").strip();
        if (cleaned.contains(",") && cleaned.contains(".")) {
            // The later one is the decimal separator.
            cleaned = cleaned.lastIndexOf(',') > cleaned.lastIndexOf('.') ? cleaned.replace(".", "").replace(',', '.') : cleaned.replace(",", "");
        } else if (cleaned.contains(",")) {
            cleaned = cleaned.replace(',', '.');
        }
        try {
            return new BigDecimal(cleaned);
        } catch (NumberFormatException e) {
            throw new Invalid("\"" + value + "\" ei ole luku");
        }
    }

    /** "25,5 %", "25.5", "0,255", "24" → percent (25.50). */
    static BigDecimal vat(String raw) {
        String value = text(raw);
        if (value == null) return null;
        BigDecimal number = decimal(value.replace("%", ""));
        if (number.compareTo(BigDecimal.ONE) < 0 && number.signum() > 0) number = number.multiply(BigDecimal.valueOf(100));
        if (number.signum() < 0 || number.compareTo(BigDecimal.valueOf(100)) > 0) throw new Invalid("ALV " + value + " ei ole 0–100 %");
        return number.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    /** "12345678", "1234567-8" → "1234567-8", checked. */
    static String businessId(String raw) {
        String value = text(raw);
        if (value == null) return null;
        String digits = value.replaceAll("[^0-9]", "");
        if (digits.length() == 7) digits = "0" + digits;
        String formatted = digits.length() == 8 ? digits.substring(0, 7) + "-" + digits.charAt(7) : value;
        if (!FinnishBusinessId.isValid(formatted)) throw new Invalid("Y-tunnus " + value + " ei ole kelvollinen");
        return formatted;
    }

    /** "040 123 4567", "+358401234567", "(09) 123 456" → "+358 40 1234567". */
    static String phone(String raw) {
        String value = text(raw);
        if (value == null) return null;
        String digits = value.replaceAll("[^0-9+]", "");
        if (digits.startsWith("00358")) digits = "+" + digits.substring(2);
        if (digits.startsWith("358")) digits = "+" + digits;
        if (digits.startsWith("0")) digits = "+358" + digits.substring(1);
        if (!digits.matches("\\+\\d{8,15}")) throw new Invalid("Puhelinnumero " + value + " ei kelpaa");
        if (digits.startsWith("+358")) {
            String national = digits.substring(4);
            int area = national.startsWith("9") ? 1 : 2;
            return "+358 " + national.substring(0, area) + " " + national.substring(area);
        }
        return digits;
    }

    static String email(String raw) {
        String value = text(raw);
        if (value == null) return null;
        String lower = value.toLowerCase(Locale.ROOT);
        if (!EMAIL.matcher(lower).matches()) throw new Invalid("Sähköposti " + value + " ei kelpaa");
        return lower;
    }

    static String postalCode(String raw) {
        String value = text(raw);
        if (value == null) return null;
        String digits = value.replaceAll("\\s", "");
        if (!digits.matches("\\d{5}")) throw new Invalid("Postinumero " + value + " ei ole viisinumeroinen");
        return digits;
    }

    /** Splits "Hämeenkatu 1, 33100 Tampere" into street, postal code and city; null when it has no postal code. */
    static String[] splitAddress(String raw) {
        String value = text(raw);
        if (value == null) return null;
        Matcher m = POSTAL.matcher(value);
        return m.matches() ? new String[] {m.group(1).strip().replaceAll(",$", ""), m.group(2), m.group(3).strip()} : null;
    }

    /** Header text in a comparable form: lower case, ä/ö/å kept, other punctuation dropped. */
    static String normalizeHeader(String header) {
        return header == null ? "" : header.toLowerCase(Locale.ROOT).replace(' ', ' ').replaceAll("[^a-z0-9åäö]+", " ").strip();
    }
}
