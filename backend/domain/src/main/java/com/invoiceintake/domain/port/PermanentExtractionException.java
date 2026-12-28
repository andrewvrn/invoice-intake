package com.invoiceintake.domain.port;

/** The document itself is the problem, a retry cannot help. The message is shown to the user. */
public class PermanentExtractionException extends RuntimeException {
    public PermanentExtractionException(String message) {
        super(message);
    }

    public PermanentExtractionException(String message, Throwable cause) {
        super(message, cause);
    }
}
