package com.invoiceintake.domain.model;

import java.util.Map;

/** @param fieldConfidence confidence per field name, 0 to 1; empty when every field has the overall confidence */
public record ExtractionResult(
        InvoiceFormat format, InvoiceData data, double confidence, Map<String, Double> fieldConfidence) {

    public ExtractionResult {
        if (!(confidence >= 0 && confidence <= 1)) {
            throw new IllegalArgumentException("confidence must be between 0 and 1");
        }
        fieldConfidence = Map.copyOf(fieldConfidence);
    }

    /** Structured formats are read exactly, there is nothing to guess. */
    public static ExtractionResult exact(InvoiceFormat format, InvoiceData data) {
        return new ExtractionResult(format, data, 1.0, Map.of());
    }
}
