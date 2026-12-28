package com.invoiceintake.domain.port;

import com.invoiceintake.domain.model.InvoiceFormat;
import com.invoiceintake.domain.model.InvoiceStatus;
import java.time.Duration;

/** Business events worth counting. Called after the transaction has committed. */
public interface IntakeMetrics {
    void uploaded(String mediaType);

    void extracted(InvoiceFormat format, InvoiceStatus status, Duration duration);

    /** A job ran out of attempts or can never succeed; its invoice is FAILED. */
    void jobBuried();
}
