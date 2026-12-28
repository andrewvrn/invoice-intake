package com.invoiceintake.domain.model;

public enum InvoiceStatus {
    RECEIVED, PROCESSING, EXTRACTED, NEEDS_REVIEW, FAILED;

    public boolean isFinal() {
        return this == EXTRACTED || this == NEEDS_REVIEW || this == FAILED;
    }
}
