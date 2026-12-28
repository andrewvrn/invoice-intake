package com.invoiceintake.domain.model;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * An invoice and the only allowed status changes:
 * RECEIVED -> PROCESSING -> EXTRACTED | NEEDS_REVIEW | FAILED.
 * PROCESSING is set by the queue, in the same step in which a worker gets the job.
 *
 * @param version the version that was read; a write is rejected when it is no longer current
 */
public record Invoice(
        UUID id,
        InvoiceStatus status,
        InvoiceFormat format,
        SourceFile source,
        InvoiceData data,
        Double confidence,
        List<Issue> issues,
        String failureReason,
        Instant createdAt,
        Instant updatedAt,
        int version) {

    public Invoice {
        issues = List.copyOf(issues);
    }

    public static Invoice received(UUID id, SourceFile source, Instant now) {
        return new Invoice(id, InvoiceStatus.RECEIVED, null, source, InvoiceData.EMPTY, null, List.of(), null, now, now, 0);
    }

    public Invoice complete(ExtractionResult result, List<Issue> found, Instant now) {
        requireNotFinal();
        var next = found.isEmpty() ? InvoiceStatus.EXTRACTED : InvoiceStatus.NEEDS_REVIEW;
        return new Invoice(id, next, result.format(), source, result.data(), result.confidence(), found, null, createdAt, now, version);
    }

    public Invoice fail(String reason, Instant now) {
        requireNotFinal();
        return new Invoice(id, InvoiceStatus.FAILED, format, source, data, confidence, issues, reason, createdAt, now, version);
    }

    private void requireNotFinal() {
        if (status.isFinal()) {
            throw new IllegalStateException("Invoice " + id + " is already " + status);
        }
    }
}
