package com.invoiceintake.application;

import com.invoiceintake.domain.port.Job;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Takes jobs from the queue and runs them on virtual threads, at most {@code batchSize} at a time. */
public class ExtractionWorker implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(ExtractionWorker.class);

    private final ProcessInvoice processInvoice;
    private final String name;
    private final int batchSize;
    private final Duration lease;
    private final Duration shutdownTimeout;
    private final Semaphore slots;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private volatile boolean stopping;

    public ExtractionWorker(
            ProcessInvoice processInvoice, String name, int batchSize, Duration lease, Duration shutdownTimeout) {
        this.processInvoice = processInvoice;
        this.name = name;
        this.batchSize = batchSize;
        this.lease = lease;
        this.shutdownTimeout = shutdownTimeout;
        this.slots = new Semaphore(batchSize);
    }

    /** Fills the free slots and returns at once. */
    public void poll() {
        int free = stopping ? 0 : slots.drainPermits();
        if (free == 0) return;
        int started = 0;
        try {
            for (Job job : processInvoice.claim(free, name, lease)) {
                executor.execute(() -> {
                    try {
                        processInvoice.process(job);
                    } finally {
                        slots.release();
                    }
                });
                started++;
            }
        } finally {
            slots.release(free - started);
        }
    }

    /** Claims one batch and waits for it. Lets tests run the worker without timers. */
    public int processOnce() {
        List<Job> claimed = processInvoice.claim(batchSize, name, lease);
        try (var tasks = Executors.newVirtualThreadPerTaskExecutor()) {
            claimed.forEach(job -> tasks.execute(() -> processInvoice.process(job)));
        }
        return claimed.size();
    }

    public void reclaimExpired() {
        processInvoice.reclaimExpired();
    }

    /** Finishes the running jobs. What does not finish in time comes back when its lease expires. */
    @Override
    public void close() {
        stopping = true;
        executor.shutdown();
        try {
            if (!executor.awaitTermination(shutdownTimeout.toMillis(), TimeUnit.MILLISECONDS)) {
                log.warn("Jobs are still running at shutdown; their leases will expire");
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
