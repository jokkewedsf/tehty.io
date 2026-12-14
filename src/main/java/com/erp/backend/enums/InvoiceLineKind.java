package com.erp.backend.enums;

public enum InvoiceLineKind {
    LABOUR,
    MATERIAL,
    PURCHASE,
    INSTALMENT,
    EXTRA_WORK,
    /** A text-only row: no quantity or price. */
    COMMENT
}
