package com.invoiceintake.domain.port;

import com.invoiceintake.domain.model.Invoice;
import java.util.Optional;
import java.util.UUID;

/** Finds invoices. Changes to an invoice belong to its job and go through {@link JobQueue}. */
public interface InvoiceRepository {
    Optional<Invoice> findById(UUID id);

    Optional<Invoice> findBySha256(String sha256);

    /**
     * Registers the invoice as the first with this number of this supplier. Atomic: of two invoices checked at
     * the same moment exactly one is the first. Asking again for the same invoice gives the same answer.
     * Values are compared in normalized form; a FAILED invoice gives its place to the next one.
     *
     * @return false when another invoice was first, so this one is a duplicate
     */
    boolean registerNumber(String supplierVat, String invoiceNumber, UUID invoiceId);

    Page<Invoice> search(SearchCriteria criteria);
}
