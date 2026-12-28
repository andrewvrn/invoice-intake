package com.invoiceintake.persistence.mongo;

import com.invoiceintake.domain.model.Invoice;
import com.invoiceintake.domain.model.InvoiceData;
import com.invoiceintake.domain.model.InvoiceFormat;
import com.invoiceintake.domain.model.InvoiceStatus;
import com.invoiceintake.domain.model.Issue;
import com.invoiceintake.domain.model.Normalize;
import com.invoiceintake.domain.model.SourceFile;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * An invoice and its extraction job in one document, so one write changes both.
 *
 * @param issueDate ISO text: it sorts and compares like a date, and no time zone can move it to another day
 * @param undated   sorts invoices without a date last in both directions; MongoDB itself puts them first or last
 */
@Document(InvoiceDocument.COLLECTION)
record InvoiceDocument(
        @Id UUID id,
        InvoiceStatus status,
        InvoiceFormat format,
        String fileSha256,
        String fileName,
        String mediaType,
        long sizeBytes,
        String storageKey,
        String supplierName,
        String supplierVat,
        String invoiceNumber,
        String invoiceNumberKey,
        String issueDate,
        boolean undated,
        String dueDate,
        String currency,
        BigDecimal netAmount,
        BigDecimal vatAmount,
        BigDecimal totalAmount,
        BigDecimal confidence,
        List<Issue> issues,
        String failureReason,
        String uploadedBy,
        Instant createdAt,
        Instant updatedAt,
        int version,
        Processing processing) {

    static final String COLLECTION = "invoices";

    enum State { PENDING, RUNNING, DONE, DEAD }

    /** The job. Times are set by the database server, so workers need not agree on the time. */
    record Processing(State state, int attempts, int maxAttempts, Instant runAfter,
            String lockedBy, Instant lockedUntil, String lastError) {}

    static InvoiceDocument of(Invoice invoice, int version, Processing processing) {
        SourceFile source = invoice.source();
        InvoiceData data = invoice.data();
        return new InvoiceDocument(
                invoice.id(), invoice.status(), invoice.format(),
                source.sha256(), source.fileName(), source.mediaType(), source.sizeBytes(), source.storageKey(),
                data.supplierName(), Normalize.vat(data.supplierVat()),
                data.invoiceNumber(), Normalize.invoiceNumber(data.invoiceNumber()),
                text(data.issueDate()), data.issueDate() == null, text(data.dueDate()),
                data.currency(), data.net(), data.vat(), data.total(),
                // Rounded down: 0.849 must not be shown as 0.85 next to LOW_CONFIDENCE.
                invoice.confidence() == null
                        ? null : BigDecimal.valueOf(invoice.confidence()).setScale(2, RoundingMode.DOWN),
                invoice.issues(), invoice.failureReason(),
                source.uploadedBy(), invoice.createdAt(), invoice.updatedAt(), version, processing);
    }

    Invoice toDomain() {
        return new Invoice(id, status, format,
                new SourceFile(fileName, mediaType, sizeBytes, fileSha256, storageKey, uploadedBy, createdAt),
                new InvoiceData(supplierName, supplierVat, invoiceNumber, date(issueDate), date(dueDate), currency,
                        netAmount, vatAmount, totalAmount),
                confidence == null ? null : confidence.doubleValue(),
                issues, failureReason, createdAt, updatedAt, version);
    }

    private static String text(LocalDate date) {
        return date == null ? null : date.toString();
    }

    private static LocalDate date(String text) {
        return text == null ? null : LocalDate.parse(text);
    }
}
