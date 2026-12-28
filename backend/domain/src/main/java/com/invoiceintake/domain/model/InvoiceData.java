package com.invoiceintake.domain.model;

import java.math.BigDecimal;
import java.time.LocalDate;

/** What was read from the document. Any field may be null: the rules decide whether that is a problem. */
public record InvoiceData(
        String supplierName,
        String supplierVat,
        String invoiceNumber,
        LocalDate issueDate,
        LocalDate dueDate,
        String currency,
        BigDecimal net,
        BigDecimal vat,
        BigDecimal total) {

    public static final InvoiceData EMPTY = new InvoiceData(null, null, null, null, null, null, null, null, null);
}
