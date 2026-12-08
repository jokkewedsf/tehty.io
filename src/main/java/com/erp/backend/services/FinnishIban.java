package com.erp.backend.services;

import java.math.BigInteger;
import java.util.Locale;

/** Finnish IBAN (FI + 16 digits) with the ISO 13616 mod-97 check. */
public final class FinnishIban {

    private FinnishIban() {
    }

    /** Removes spaces and upper-cases; returns null for blank input. */
    public static String compact(String value) {
        if (value == null || value.isBlank()) return null;
        return value.replaceAll("\\s", "").toUpperCase(Locale.ROOT);
    }

    public static boolean isValid(String value) {
        String iban = compact(value);
        if (iban == null || !iban.matches("FI\\d{16}")) return false;
        String rearranged = iban.substring(4) + iban.substring(0, 4);
        StringBuilder digits = new StringBuilder();
        for (char c : rearranged.toCharArray()) {
            digits.append(Character.isLetter(c) ? String.valueOf(c - 'A' + 10) : String.valueOf(c));
        }
        return new BigInteger(digits.toString()).mod(BigInteger.valueOf(97)).intValue() == 1;
    }

    /** Groups of four for printing: FI21 1234 5600 0007 85. */
    public static String format(String value) {
        String iban = compact(value);
        if (iban == null) return null;
        return iban.replaceAll("(.{4})(?!$)", "$1 ");
    }
}
