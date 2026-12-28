package com.invoiceintake.domain.port;

import com.invoiceintake.domain.model.Invoice;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * Durable queue with leases, at-least-once delivery.
 *
 * <p>An invoice and its job always change together, so every method here is atomic by itself. A database
 * without transactions over several documents can keep that promise too: it stores the two as one.
 *
 * <p>complete, retry and bury return false when the caller lost the lease; nothing is written then.
 */
public interface JobQueue {
    /**
     * Stores a new invoice together with its job.
     *
     * @throws DuplicateFileException when an invoice with the same file hash exists, also under a race
     */
    void enqueue(Invoice invoice);

    /** Takes up to {@code batch} ready jobs and marks their invoices PROCESSING; no job goes to two workers at once. */
    List<Job> claim(int batch, String worker, Duration lease);

    /** @param result the invoice in its final status */
    boolean complete(Job job, Invoice result);

    boolean retry(Job job, Duration delay, String error);

    /**
     * No more attempts.
     *
     * @param failed the invoice in status FAILED
     * @param error  for the job record; must not contain data from the invoice
     */
    boolean bury(Job job, Invoice failed, String error);

    /**
     * Returns jobs with an expired lease to the queue. Jobs without attempts left are buried instead,
     * so a file that kills its worker does not go round forever; their invoices become FAILED.
     *
     * @return invoices of the buried jobs
     */
    List<UUID> reclaimExpired(String failureReason);

    Backlog backlog();

    /**
     * Jobs waiting for a worker.
     *
     * @param oldestWait how long the oldest job has been ready; a job in a retry pause is not ready yet
     */
    record Backlog(long pending, Duration oldestWait) {}

    class DuplicateFileException extends RuntimeException {
        public DuplicateFileException(Throwable cause) {
            super("This file is already stored", cause);
        }
    }
}
