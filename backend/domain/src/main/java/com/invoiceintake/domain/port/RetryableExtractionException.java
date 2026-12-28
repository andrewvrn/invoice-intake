package com.invoiceintake.domain.port;

/** Something around the document failed (timeout, OCR service down), a later attempt may work. */
public class RetryableExtractionException extends RuntimeException {
    public RetryableExtractionException(String message) {
        super(message);
    }

    public RetryableExtractionException(String message, Throwable cause) {
        super(message, cause);
    }
}
