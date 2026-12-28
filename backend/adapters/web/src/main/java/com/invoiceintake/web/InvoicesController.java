package com.invoiceintake.web;

import com.invoiceintake.api.InvoicesApi;
import com.invoiceintake.api.model.InvoiceDto;
import com.invoiceintake.api.model.InvoicePageDto;
import com.invoiceintake.api.model.InvoiceSortDto;
import com.invoiceintake.api.model.InvoiceStatusDto;
import com.invoiceintake.api.model.UploadResultDto;
import com.invoiceintake.application.InvoiceQueries;
import com.invoiceintake.application.UploadInvoice;
import com.invoiceintake.domain.model.InvoiceStatus;
import com.invoiceintake.domain.port.SearchCriteria;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/** Implements the interface generated from openapi.yaml: drifting from the contract does not compile. */
@RestController
@PreAuthorize("hasAnyRole('finance-clerk', 'finance-reviewer', 'auditor')")
class InvoicesController implements InvoicesApi {
    private final UploadInvoice uploadInvoice;
    private final InvoiceQueries queries;
    private final HttpServletRequest request; // a proxy for the current request

    InvoicesController(UploadInvoice uploadInvoice, InvoiceQueries queries, HttpServletRequest request) {
        this.uploadInvoice = uploadInvoice;
        this.queries = queries;
        this.request = request;
    }

    @Override
    @PreAuthorize("hasAnyRole('finance-clerk', 'finance-reviewer')")
    public ResponseEntity<UploadResultDto> uploadInvoice(MultipartFile file) {
        UploadInvoice.Result result;
        try {
            result = uploadInvoice.upload(file.getInputStream(), file.getOriginalFilename(), actor());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        var invoice = result.invoice();
        var location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/invoices/{id}").build(invoice.id()).getRawPath();
        return ResponseEntity.status(result.created() ? HttpStatus.ACCEPTED : HttpStatus.OK)
                .header(HttpHeaders.LOCATION, location)
                .body(new UploadResultDto(invoice.id(), InvoiceDtos.status(invoice.status())));
    }

    @Override
    public ResponseEntity<InvoiceDto> getInvoice(UUID id) {
        return ResponseEntity.ok(InvoiceDtos.invoice(queries.get(id, actor())));
    }

    @Override
    public ResponseEntity<InvoicePageDto> searchInvoices(String supplier, String number, LocalDate from, LocalDate to,
            InvoiceStatusDto status, Integer page, Integer size, InvoiceSortDto sort) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new InvalidRequestException("'from' must not be after 'to'");
        }
        var criteria = new SearchCriteria(supplier, number, from, to,
                status == null ? null : InvoiceStatus.valueOf(status.name()),
                SearchCriteria.Sort.valueOf(sort.name()), page, size);
        return ResponseEntity.ok(InvoiceDtos.page(queries.search(criteria)));
    }

    @Override
    public ResponseEntity<Resource> downloadInvoiceFile(UUID id) {
        InvoiceQueries.Download download;
        try {
            download = queries.download(id, actor());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        var source = download.invoice().source();
        // Attachment and nosniff: an uploaded file never runs as a page on our domain.
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(source.mediaType()))
                .contentLength(source.sizeBytes())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(source.fileName(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(new InputStreamResource(download.content()));
    }

    private String actor() {
        return request.getUserPrincipal().getName();
    }
}
