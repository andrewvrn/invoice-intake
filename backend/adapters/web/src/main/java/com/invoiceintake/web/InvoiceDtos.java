package com.invoiceintake.web;

import com.invoiceintake.api.model.InvoiceDataDto;
import com.invoiceintake.api.model.InvoiceDto;
import com.invoiceintake.api.model.InvoiceFormatDto;
import com.invoiceintake.api.model.InvoicePageDto;
import com.invoiceintake.api.model.InvoiceStatusDto;
import com.invoiceintake.api.model.IssueCodeDto;
import com.invoiceintake.api.model.IssueDto;
import com.invoiceintake.api.model.MoneyDto;
import com.invoiceintake.api.model.SourceFileDto;
import com.invoiceintake.domain.model.Invoice;
import com.invoiceintake.domain.model.InvoiceData;
import com.invoiceintake.domain.model.InvoiceStatus;
import com.invoiceintake.domain.port.Page;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/** Domain to contract. */
final class InvoiceDtos {
    private InvoiceDtos() {}

    static InvoiceDto invoice(Invoice invoice) {
        var source = invoice.source();
        var dto = new InvoiceDto()
                .id(invoice.id())
                .status(status(invoice.status()))
                .source(new SourceFileDto()
                        .fileName(source.fileName())
                        .mediaType(source.mediaType())
                        .sizeBytes(source.sizeBytes())
                        .sha256(source.sha256())
                        .uploadedBy(source.uploadedBy())
                        .uploadedAt(time(source.uploadedAt())))
                .issues(invoice.issues().stream()
                        .map(i -> new IssueDto()
                                .code(IssueCodeDto.valueOf(i.code().name())).field(i.field()).message(i.message()))
                        .toList())
                .failureReason(invoice.failureReason())
                .createdAt(time(invoice.createdAt()))
                .updatedAt(time(invoice.updatedAt()))
                .version(invoice.version());
        if (invoice.format() != null) dto.format(InvoiceFormatDto.valueOf(invoice.format().name()));
        if (invoice.confidence() != null) dto.confidence(BigDecimal.valueOf(invoice.confidence()));
        if (!invoice.data().equals(InvoiceData.EMPTY)) dto.data(data(invoice.data()));
        return dto;
    }

    static InvoicePageDto page(Page<Invoice> page) {
        return new InvoicePageDto()
                .items(page.items().stream().map(InvoiceDtos::invoice).toList())
                .page(page.page())
                .size(page.size())
                .totalItems(page.totalItems())
                .totalPages(page.totalPages());
    }

    static InvoiceStatusDto status(InvoiceStatus status) {
        return InvoiceStatusDto.valueOf(status.name());
    }

    private static InvoiceDataDto data(InvoiceData data) {
        return new InvoiceDataDto()
                .supplierName(data.supplierName())
                .supplierVat(data.supplierVat())
                .invoiceNumber(data.invoiceNumber())
                .issueDate(data.issueDate())
                .dueDate(data.dueDate())
                .net(money(data.net(), data.currency()))
                .vat(money(data.vat(), data.currency()))
                .total(money(data.total(), data.currency()));
    }

    private static MoneyDto money(BigDecimal amount, String currency) {
        return amount == null ? null : new MoneyDto().amount(amount.setScale(2).toPlainString()).currency(currency);
    }

    private static OffsetDateTime time(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
