package com.erp.backend.services;

/** Finnish business ID (Y-tunnus), e.g. 1234567-1: seven digits, a hyphen and a check digit. */
public final class FinnishBusinessId {

    private static final int[] WEIGHTS = {7, 9, 10, 5, 8, 4, 2};

    private FinnishBusinessId() {
    }

    public static boolean isValid(String value) {
        if (value == null) return false;
        String id = value.trim();
        if (!id.matches("\\d{7}-\\d")) return false;
        int sum = 0;
        for (int i = 0; i < 7; i++) {
            sum += (id.charAt(i) - '0') * WEIGHTS[i];
        }
        int remainder = sum % 11;
        if (remainder == 1) return false;
        int check = remainder == 0 ? 0 : 11 - remainder;
        return check == id.charAt(8) - '0';
    }
}
