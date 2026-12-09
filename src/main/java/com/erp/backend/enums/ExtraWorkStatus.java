package com.erp.backend.enums;

/** An extra work order is priced, sent to the customer, and approved or rejected. */
public enum ExtraWorkStatus {
    /** Recorded, waiting for a price or the customer's answer. */
    PENDING,
    APPROVED,
    REJECTED
}
