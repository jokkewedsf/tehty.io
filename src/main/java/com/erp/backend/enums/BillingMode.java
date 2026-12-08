package com.erp.backend.enums;

/** How a job is billed to the customer. */
public enum BillingMode {
    /** Laskutustyö: hours and materials are billed as they are logged. */
    TIME_AND_MATERIAL,
    /** Urakka: a fixed price billed by payment schedule; hours and materials are only costs. */
    FIXED_PRICE
}
