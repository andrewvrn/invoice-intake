package com.invoiceintake.persistence.postgres;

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
import org.springframework.data.annotation.Version;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

/** The table row. Keeps Spring Data annotations out of the domain. */
@Table("invoice")
record InvoiceRow(
        @Id UUID id,
        InvoiceStatus status,
        InvoiceFormat format,
        @Column("file_sha256") String fileSha256,
        String fileName,
        String mediaType,
        long sizeBytes,
        String storageKey,
        String supplierName,
        String supplierVat,
        String invoiceNumber,
        String invoiceNumberKey,
        LocalDate issueDate,
        LocalDate dueDate,
        String currency,
        BigDecimal netAmount,
        BigDecimal vatAmount,
        BigDecimal totalAmount,
        BigDecimal confidence,
        Issues issues,
        String failureReason,
        String uploadedBy,
        Instant createdAt,
        Instant updatedAt,
        @Version Integer version) {

    /** Own type, so that the JSONB converter applies to this column only. */
    record Issues(List<Issue> items) {}

    static InvoiceRow of(Invoice invoice, Integer version) {
        SourceFile source = invoice.source();
        InvoiceData data = invoice.data();
        return new InvoiceRow(
                invoice.id(), invoice.status(), invoice.format(),
                source.sha256(), source.fileName(), source.mediaType(), source.sizeBytes(), source.storageKey(),
                data.supplierName(), Normalize.vat(data.supplierVat()),
                data.invoiceNumber(), Normalize.invoiceNumber(data.invoiceNumber()),
                data.issueDate(), data.dueDate(), data.currency(), data.net(), data.vat(), data.total(),
                // Rounded down: 0.849 must not be shown as 0.85 next to LOW_CONFIDENCE.
                invoice.confidence() == null
                        ? null : BigDecimal.valueOf(invoice.confidence()).setScale(2, RoundingMode.DOWN),
                new Issues(invoice.issues()), invoice.failureReason(),
                source.uploadedBy(), invoice.createdAt(), invoice.updatedAt(), version);
    }

    Invoice toDomain() {
        return new Invoice(id, status, format,
                new SourceFile(fileName, mediaType, sizeBytes, fileSha256, storageKey, uploadedBy, createdAt),
                new InvoiceData(supplierName, supplierVat, invoiceNumber, issueDate, dueDate, currency,
                        netAmount, vatAmount, totalAmount),
                confidence == null ? null : confidence.doubleValue(),
                issues.items(), failureReason, createdAt, updatedAt, version);
    }
}
