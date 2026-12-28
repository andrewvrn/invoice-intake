package com.invoiceintake.application;

import com.invoiceintake.domain.model.Invoice;
import com.invoiceintake.domain.port.AuditLog;
import com.invoiceintake.domain.port.DocumentStorage;
import com.invoiceintake.domain.port.InvoiceRepository;
import com.invoiceintake.domain.port.Page;
import com.invoiceintake.domain.port.SearchCriteria;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.UUID;

/** Everything that reads invoices, with the audit trail that goes with it. */
public class InvoiceQueries {
    private final InvoiceRepository invoices;
    private final DocumentStorage storage;
    private final AuditLog audit;

    public InvoiceQueries(InvoiceRepository invoices, DocumentStorage storage, AuditLog audit) {
        this.invoices = invoices;
        this.storage = storage;
        this.audit = audit;
    }

    public record Download(Invoice invoice, InputStream content) {}

    public Invoice get(UUID id, String actor) {
        Invoice invoice = find(id);
        // Clients poll while the invoice is processed. Only a view of the outcome is worth a journal entry.
        if (invoice.status().isFinal()) audit.record(id, actor, AuditLog.Action.VIEWED, Map.of());
        return invoice;
    }

    public Page<Invoice> search(SearchCriteria criteria) {
        return invoices.search(criteria);
    }

    /** The caller closes the stream. */
    public Download download(UUID id, String actor) throws IOException {
        Invoice invoice = find(id);
        InputStream content = storage.open(invoice.source().storageKey());
        try {
            audit.record(id, actor, AuditLog.Action.DOWNLOADED, Map.of());
        } catch (RuntimeException e) {
            content.close();
            throw e;
        }
        return new Download(invoice, content);
    }

    private Invoice find(UUID id) {
        return invoices.findById(id).orElseThrow(() -> new InvoiceNotFoundException(id));
    }

    public static class InvoiceNotFoundException extends RuntimeException {
        public InvoiceNotFoundException(UUID id) {
            super("There is no invoice " + id);
        }
    }
}
