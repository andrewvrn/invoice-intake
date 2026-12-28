package com.invoiceintake.domain.port;

import com.invoiceintake.domain.model.InvoiceStatus;
import java.time.LocalDate;

/**
 * Null means "any".
 *
 * @param supplier part of the name, or a VAT number
 * @param from     first invoice date, inclusive
 * @param to       last invoice date, inclusive
 */
public record SearchCriteria(
        String supplier, String number, LocalDate from, LocalDate to, InvoiceStatus status, Sort sort, int page, int size) {

    public enum Sort { CREATED_DESC, CREATED_ASC, ISSUE_DATE_DESC, ISSUE_DATE_ASC }
}
