package com.invoiceintake;

import static org.assertj.core.api.Assertions.assertThat;

import com.invoiceintake.application.ExtractionWorker;
import com.invoiceintake.application.ProcessInvoice;
import com.invoiceintake.domain.model.Ids;
import com.invoiceintake.domain.model.Invoice;
import com.invoiceintake.domain.model.SourceFile;
import com.invoiceintake.domain.port.InvoiceRepository;
import com.invoiceintake.domain.port.Job;
import com.invoiceintake.domain.port.JobQueue;
import com.invoiceintake.domain.port.SearchCriteria;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Several workers on one queue. */
class JobQueueConcurrencyIT extends IntegrationTest {
    private static final int WORKERS = 4;
    private static final int JOBS = 100;
    private static final Duration LEASE = Duration.ofMinutes(2);

    @Autowired JobQueue jobs;
    @Autowired InvoiceRepository invoices;
    @Autowired ProcessInvoice processInvoice;

    @Test
    void everyJobGoesToExactlyOneWorker() throws Exception {
        List<UUID> expected = enqueue(JOBS);
        var claimed = new ConcurrentLinkedQueue<Job>();
        inParallel(worker -> {
            int taken = 0;
            for (List<Job> batch; !(batch = jobs.claim(5, worker, LEASE)).isEmpty(); ) {
                claimed.addAll(batch);
                taken += batch.size();
            }
            return taken;
        });
        assertThat(claimed).extracting(Job::invoiceId).containsExactlyInAnyOrderElementsOf(expected);
        assertThat(claimed).allMatch(job -> job.attempts() == 1);
    }

    @Test
    void everyInvoiceIsProcessedOnceAndCompletely() throws Exception {
        for (int i = 0; i < JOBS; i++) {
            assertThat(upload(sample.replace("2026-0142", "2026-" + (1000 + i)))).hasStatus(202);
        }
        List<Integer> perWorker = inParallel(name -> {
            int done = 0;
            try (var worker = new ExtractionWorker(processInvoice, name, 5, LEASE, Duration.ofSeconds(10))) {
                for (int n; (n = worker.processOnce()) > 0; ) done += n;
            }
            return done;
        });
        assertThat(perWorker.stream().mapToInt(Integer::intValue).sum()).isEqualTo(JOBS);
        assertThat(db.jobStates()).hasSize(JOBS).containsOnly("DONE");
        assertThat(db.auditActions()).filteredOn("EXTRACTED"::equals).hasSize(JOBS);
    }

    /** All copies are in one batch, so they are checked side by side. */
    @Test
    void ofInvoicesWithOneNumberExactlyOneIsNotADuplicate() throws Exception {
        for (int round = 0; round < 5; round++) {
            db.clear();
            for (int i = 0; i < 5; i++) upload(sample.replace("PO-7781", "PO-" + round + i));
            assertThat(worker.processOnce()).isEqualTo(5);
            var found = invoices.search(new SearchCriteria(null, "2026-0142", null, null, null,
                    SearchCriteria.Sort.CREATED_ASC, 0, 20)).items();
            assertThat(found).hasSize(5);
            assertThat(found).filteredOn(invoice -> invoice.issues().isEmpty()).as("round " + round).hasSize(1);
        }
    }

    @Test
    void jobsOfACrashedWorkerAreTakenOverOnce() throws Exception {
        List<UUID> expected = enqueue(20);
        List<Job> lost = jobs.claim(20, "crashed", LEASE);
        assertThat(lost).hasSize(20);
        db.expireLeases();

        var claimed = new ConcurrentLinkedQueue<Job>();
        inParallel(worker -> {
            jobs.reclaimExpired("gave up");
            for (List<Job> batch; !(batch = jobs.claim(5, worker, LEASE)).isEmpty(); ) claimed.addAll(batch);
            return 0;
        });
        assertThat(claimed).extracting(Job::invoiceId).containsExactlyInAnyOrderElementsOf(expected);
        assertThat(claimed).allMatch(job -> job.attempts() == 2);
        // The crashed worker was only slow and comes back with its result.
        assertThat(lost).noneMatch(job -> jobs.retry(job, Duration.ZERO, "late"));
    }

    private interface Work {
        int run(String worker) throws Exception;
    }

    /** All workers start at the same moment. */
    private static List<Integer> inParallel(Work work) throws Exception {
        var start = new CyclicBarrier(WORKERS);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var futures = java.util.stream.IntStream.range(0, WORKERS).mapToObj(i -> pool.submit((Callable<Integer>) () -> {
                start.await();
                return work.run("worker-" + i);
            })).toList();
            var results = new java.util.ArrayList<Integer>();
            for (var future : futures) results.add(future.get());
            return results;
        }
    }

    private List<UUID> enqueue(int count) {
        Instant now = Instant.parse("2026-11-20T10:15:30Z");
        return java.util.stream.IntStream.range(0, count).mapToObj(i -> {
            var source = new SourceFile("a.pdf", "application/pdf", 1, "%064d".formatted(i), "key" + i, "clerk", now);
            var invoice = Invoice.received(Ids.newId(now), source, now);
            jobs.enqueue(invoice);
            return invoice.id();
        }).toList();
    }
}
