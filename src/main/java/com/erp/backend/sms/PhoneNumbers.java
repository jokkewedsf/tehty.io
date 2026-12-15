package com.erp.backend.sms;

/** Finnish phone numbers into the international form text messages need: "040 123 4567" → "+358401234567". */
public final class PhoneNumbers {

    private PhoneNumbers() {
    }

    /** The number in +358… form, or null when it cannot be a phone number. */
    public static String toE164(String raw) {
        if (raw == null) return null;
        String n = raw.replaceAll("[\\s\\-().]", "");
        if (n.startsWith("00")) n = "+" + n.substring(2);
        else if (n.startsWith("0")) n = "+358" + n.substring(1);
        else if (!n.startsWith("+")) n = "+358" + n;
        return n.matches("\\+[1-9]\\d{7,14}") ? n : null;
    }

    /** Finnish mobile numbers start 04x or 050; text messages to landlines do not arrive. */
    public static boolean isFinnishMobile(String e164) {
        return e164 != null && (e164.startsWith("+3584") || e164.startsWith("+35850"));
    }
}
