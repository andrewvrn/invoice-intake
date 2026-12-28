package com.invoiceintake.application;

import com.invoiceintake.domain.model.ExtractionResult;
import com.invoiceintake.domain.model.Invoice;
import com.invoiceintake.domain.model.InvoiceData;
import com.invoiceintake.domain.port.AuditLog;
import com.invoiceintake.domain.port.Document;
import com.invoiceintake.domain.port.DocumentStorage;
import com.invoiceintake.domain.port.IntakeMetrics;
import com.invoiceintake.domain.port.InvoiceExtractor;
import com.invoiceintake.domain.port.InvoiceRepository;
import com.invoiceintake.domain.port.Job;
import com.invoiceintake.domain.port.JobQueue;
import com.invoiceintake.domain.port.PermanentExtractionException;
import com.invoiceintake.domain.port.Transactions;
import com.invoiceintake.domain.rules.InvoiceRules;
import com.invoiceintake.domain.rules.RuleContext;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Extraction, checks and the final status of one invoice. Delivery is at least once: extraction depends
 * only on the file, and the result is written only while this worker still holds the lease.
 */
public class ProcessInvoice {
    private static final Logger log = LoggerFactory.getLogger(ProcessInvoice.class);
    private static final String ACTOR = "system:worker";
    private static final Duration BASE_DELAY = Duration.ofSeconds(5);

    private final InvoiceRepository invoices;
    private final JobQueue jobs;
    private final DocumentStorage storage;
    private final AuditLog audit;
    private final Transactions transactions;
    private final List<InvoiceExtractor> extractors;
    private final double reviewThreshold;
    private final Duration timeout;
    private final IntakeMetrics metrics;
    private final Clock clock;

    public ProcessInvoice(InvoiceRepository invoices, JobQueue jobs, DocumentStorage storage, AuditLog audit,
            Transactions transactions, List<InvoiceExtractor> extractors, double reviewThreshold,
            Duration timeout, IntakeMetrics metrics, Clock clock) {
        this.invoices = invoices;
        this.jobs = jobs;
        this.storage = storage;
        this.audit = audit;
        this.transactions = transactions;
        this.extractors = List.copyOf(extractors);
        this.reviewThreshold = reviewThreshold;
        this.timeout = timeout;
        this.metrics = metrics;
        this.clock = clock;
    }

    public List<Job> claim(int batch, String worker, Duration lease) {
        return jobs.claim(batch, worker, lease);
    }

    public void process(Job job) {
        long started = System.nanoTime();
        try {
            Invoice invoice = load(job.invoiceId());
            ExtractionResult result = extractInTime(invoice);
            Duration extraction = Duration.ofNanos(System.nanoTime() - started);
            Invoice saved = checked(invoice, result);
            transactions.run(() -> {
                requireLease(jobs.complete(job, saved));
                audit.record(saved.id(), ACTOR, AuditLog.Action.EXTRACTED, Map.of("status", saved.status().name()));
            });
            metrics.extracted(saved.format(), saved.status(), extraction);
            log.info("Invoice {} processed, attempt {}", job.invoiceId(), job.attempts());
        } catch (LeaseLostException e) {
            log.warn("Lease lost for invoice {}, dropping the result", job.invoiceId());
        } catch (PermanentExtractionException e) {
            log.info("Invoice {} cannot be processed: {}", job.invoiceId(), e.getMessage());
            fail(job, e.getMessage(), e.getMessage());
        } catch (Exception e) {
            log.warn("Invoice {} failed on attempt {} of {}", job.invoiceId(), job.attempts(), job.maxAttempts(), e);
            retryOrFail(job, e);
        }
    }

    /** Returns jobs of crashed workers to the queue. */
    public void reclaimExpired() {
        List<UUID> buried = transactions.inTransaction(() -> {
            List<UUID> ids = jobs.reclaimExpired("Processing did not finish after several attempts");
            ids.forEach(this::recordFailure);
            return ids;
        });
        buried.forEach(id -> metrics.jobBuried());
    }

    /** A hostile file may keep a parser busy for hours. Its thread cannot be killed, but nobody waits for it. */
    private ExtractionResult extractInTime(Invoice invoice) throws Exception {
        var task = new FutureTask<>(() -> extract(invoice));
        Thread.ofVirtual().name("extract-" + invoice.id()).start(task);
        try {
            return task.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (ExecutionException e) {
            throw e.getCause() instanceof Exception cause ? cause : e;
        } finally {
            task.cancel(true); // no effect when it is done
        }
    }

    private ExtractionResult extract(Invoice invoice) throws IOException {
        var source = invoice.source();
        var document = new Document(source.mediaType(), source.sha256(), source.sizeBytes(),
                () -> storage.open(source.storageKey()));
        for (InvoiceExtractor extractor : extractors) {
            if (extractor.supports(document)) return extractor.extract(document);
        }
        throw new PermanentExtractionException("The document format is not supported");
    }

    private Invoice checked(Invoice invoice, ExtractionResult result) {
        InvoiceData data = result.data();
        boolean sameNumber = data.supplierVat() != null && data.invoiceNumber() != null
                && !invoices.registerNumber(data.supplierVat(), data.invoiceNumber(), invoice.id());
        var context = new RuleContext(result.confidence(), reviewThreshold, sameNumber, LocalDate.now(clock));
        return invoice.complete(result, InvoiceRules.check(data, context), now());
    }

    private void retryOrFail(Job job, Exception error) {
        // The class name is enough for the job table; messages may contain data from the invoice.
        String reason = error.getClass().getSimpleName();
        if (job.isLastAttempt()) {
            fail(job, reason, "Processing failed after " + job.attempts() + " attempts");
        } else if (!jobs.retry(job, backoff(job.attempts()), reason)) {
            log.warn("Lease lost for invoice {}, not scheduling a retry", job.invoiceId());
        }
    }

    private void fail(Job job, String jobError, String userReason) {
        try {
            transactions.run(() -> {
                Invoice invoice = load(job.invoiceId());
                // Already final: another worker took the job over and finished it.
                requireLease(!invoice.status().isFinal()
                        && jobs.bury(job, invoice.fail(userReason, now()), jobError));
                recordFailure(job.invoiceId());
            });
            metrics.jobBuried();
        } catch (LeaseLostException e) {
            log.warn("Lease lost for invoice {}, not marking it as failed", job.invoiceId());
        }
    }

    private void recordFailure(UUID id) {
        audit.record(id, ACTOR, AuditLog.Action.FAILED, Map.of());
    }

    /** 5 s x 2^attempts, plus up to 20 % so that jobs that failed together do not come back together. */
    static Duration backoff(int attempts) {
        long millis = BASE_DELAY.toMillis() << Math.min(attempts, 10);
        return Duration.ofMillis(millis + ThreadLocalRandom.current().nextLong(millis / 5));
    }

    private Invoice load(UUID id) {
        return invoices.findById(id).orElseThrow(() -> new IllegalStateException("Invoice " + id + " does not exist"));
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }

    private static void requireLease(boolean held) {
        if (!held) throw new LeaseLostException();
    }

    private static class LeaseLostException extends RuntimeException {}
}
