package com.erp.backend.services;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class FinnishMoney {

    public static final BigDecimal VAT_RATE = new BigDecimal("0.255");
    public static final BigDecimal HOUSEHOLD_RATE = new BigDecimal("0.40");
    public static final BigDecimal HOUSEHOLD_DEDUCTIBLE = new BigDecimal("150");
    public static final BigDecimal HOUSEHOLD_CAP = new BigDecimal("2100");
    public static final String PAYMENT_TERMS = "14 päivää netto";
    public static final String SELLER_NAME = "Nordic Service Oy";
    public static final String SELLER_BUSINESS_ID = "2481563-4";
    /** Checksum-valid but fictional account for the demo company. */
    public static final String DEMO_IBAN = "FI0600000000000000";

    private FinnishMoney() {
    }

    public static BigDecimal money(BigDecimal value) {
        if (value == null) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    /** Viitenumero: weights 7, 3 and 1 from the right, check digit appended. */
    public static String referenceNumber(String base) {
        String digits = base == null ? "" : base.replaceAll("\\D", "");
        int[] weights = {7, 3, 1};
        int sum = 0;
        for (int i = 0; i < digits.length(); i++) {
            int digit = digits.charAt(digits.length() - 1 - i) - '0';
            sum += digit * weights[i % 3];
        }
        int check = (10 - (sum % 10)) % 10;
        return digits + check;
    }

    /**
     * 2026–2027 household credit: 40% of VAT-inclusive labour, minus the 150 euro
     * annual deductible, capped at 2 100 euro per person.
     */
    public static BigDecimal householdCredit(BigDecimal labourNet) {
        if (labourNet == null || labourNet.signum() <= 0) {
            return money(BigDecimal.ZERO);
        }
        BigDecimal gross = money(labourNet.multiply(BigDecimal.ONE.add(VAT_RATE)));
        BigDecimal raw = money(gross.multiply(HOUSEHOLD_RATE));
        BigDecimal afterDeductible = raw.subtract(HOUSEHOLD_DEDUCTIBLE);
        if (afterDeductible.signum() < 0) {
            afterDeductible = BigDecimal.ZERO;
        }
        if (afterDeductible.compareTo(HOUSEHOLD_CAP) > 0) {
            afterDeductible = HOUSEHOLD_CAP;
        }
        return money(afterDeductible);
    }
}
