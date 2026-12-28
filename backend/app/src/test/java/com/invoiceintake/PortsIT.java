package com.invoiceintake;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.invoiceintake.domain.model.ExtractionResult;
import com.invoiceintake.domain.model.Ids;
import com.invoiceintake.domain.model.Invoice;
import com.invoiceintake.domain.model.InvoiceData;
import com.invoiceintake.domain.model.InvoiceFormat;
import com.invoiceintake.domain.model.InvoiceStatus;
import com.invoiceintake.domain.model.Issue;
import com.invoiceintake.domain.model.IssueCode;
import com.invoiceintake.domain.model.SourceFile;
import com.invoiceintake.domain.port.InvoiceRepository;
import com.invoiceintake.domain.port.Job;
import com.invoiceintake.domain.port.JobQueue;
import com.invoiceintake.domain.port.SearchCriteria;
import com.invoiceintake.domain.port.SearchCriteria.Sort;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** What every database adapter must do. The rest of the application relies on exactly this. */
class PortsIT extends IntegrationTest {
    private static final Duration LEASE = Duration.ofMinutes(2);
    private static final Instant NOW = Instant.parse("2026-11-20T10:15:30.123Z");
    private static final LocalDate DAY = LocalDate.of(2026, 11, 16);

    @Autowired JobQueue jobs;
    @Autowired InvoiceRepository invoices;

    // --- invoices

    @Test
    void anInvoiceComesBackAsItWasStored() {
        Invoice received = enqueue(NOW);
        assertThat(invoices.findById(received.id())).contains(received);
        assertThat(invoices.findBySha256(received.source().sha256())).contains(received);
        assertThat(invoices.findById(UUID.randomUUID())).isEmpty();
        assertThat(invoices.findBySha256("f".repeat(64))).isEmpty();

        Job job = claimOne("w");
        var data = new InvoiceData("Société $Exemple", "BE0999999922", "fa.2026 / 1", DAY, DAY.plusDays(30), "EUR",
                new BigDecimal("1200.00"), new BigDecimal("0.10"), new BigDecimal("999999999999.99"));
        var issue = new Issue(IssueCode.TOTAL_MISMATCH, "total", "$message with a dollar");
        Invoice done = load(job).complete(
                new ExtractionResult(InvoiceFormat.PDF_TEXT, data, 0.849, Map.of()), List.of(issue), NOW.plusMillis(5));
        assertThat(jobs.complete(job, done)).isTrue();

        Invoice stored = load(job);
        assertThat(stored.data()).isEqualTo(data);
        assertThat(stored.issues()).containsExactly(issue);
        assertThat(stored.status()).isEqualTo(InvoiceStatus.NEEDS_REVIEW);
        assertThat(stored.format()).isEqualTo(InvoiceFormat.PDF_TEXT);
        assertThat(stored.confidence()).as("rounded down").isEqualTo(0.84);
        assertThat(stored.source()).isEqualTo(received.source());
        assertThat(stored.updatedAt()).isEqualTo(NOW.plusMillis(5));
        assertThat(stored.version()).isGreaterThan(received.version());
    }

    @Test
    void theSameFileIsStoredOnce() {
        Invoice first = enqueue(NOW);
        var copy = Invoice.received(Ids.newId(NOW), first.source(), NOW);
        assertThatThrownBy(() -> jobs.enqueue(copy)).isInstanceOf(JobQueue.DuplicateFileException.class);
        assertThat(invoices.findById(copy.id())).isEmpty();
        assertThat(db.jobStates()).hasSize(1);
    }

    @Test
    void onlyTheFirstInvoiceOwnsANumber() {
        UUID first = enqueue(NOW).id();
        UUID second = enqueue(NOW).id();
        assertThat(invoices.registerNumber("BE0999999922", "2026-01", first)).isTrue();
        assertThat(invoices.registerNumber("BE0999999922", "2026-01", first)).as("a retry").isTrue();
        assertThat(invoices.registerNumber("be 0999.999.922", "2026-01 ", second)).isFalse();
        assertThat(invoices.registerNumber("BE0999999922", "2026-01", first)).as("still the first").isTrue();
        assertThat(invoices.registerNumber("BE0999999823", "2026-01", second)).as("other supplier").isTrue();
        assertThat(invoices.registerNumber("BE0999999922", "2026-02", second)).as("other number").isTrue();
        assertThat(invoices.registerNumber(null, "2026-01", second)).as("nothing to compare").isTrue();
    }

    @Test
    void aFailedInvoiceGivesItsNumberAway() {
        enqueue(NOW);
        Job job = claimOne("w");
        assertThat(invoices.registerNumber("BE0999999922", "1", job.invoiceId())).isTrue();
        jobs.bury(job, load(job).fail("reason", NOW), "error");
        UUID next = enqueue(NOW).id();
        assertThat(invoices.registerNumber("BE0999999922", "1", next)).isTrue();
        assertThat(invoices.registerNumber("BE0999999922", "1", enqueue(NOW).id())).isFalse();
    }

    @Test
    void searchCombinesFilters() {
        Invoice eclair = store("Éclair & Fils (Gent) SA", "BE0999999922", "2026.01", DAY);
        Invoice other = store("100% Papier_NV", "BE0999999823", "2026-02", DAY.plusDays(1));

        assertThat(search("éclair", null, null, null, null)).containsExactly(eclair.id());
        assertThat(search("FILS (g", null, null, null, null)).containsExactly(eclair.id());
        assertThat(search("BE 0999.999.922", null, null, null, null)).containsExactly(eclair.id());
        assertThat(search("0%", null, null, null, null)).containsExactly(other.id());
        assertThat(search("r_n", null, null, null, null)).containsExactly(other.id());
        assertThat(search(".*", null, null, null, null)).isEmpty();
        assertThat(search("$", null, null, null, null)).isEmpty();

        assertThat(search(null, "202601", null, null, null)).containsExactly(eclair.id());
        assertThat(search(null, " . ", null, null, null)).isEmpty();
        assertThat(search(null, null, DAY, DAY, null)).containsExactly(eclair.id());
        assertThat(search(null, null, DAY.plusDays(1), null, null)).containsExactly(other.id());
        assertThat(search(null, null, null, null, InvoiceStatus.EXTRACTED)).hasSize(2);
        assertThat(search("éclair", "2026-02", null, null, null)).isEmpty();
    }

    @Test
    void searchSortsAndPages() {
        UUID undated = store("N", null, "1", null, NOW.plusSeconds(1)).id();
        UUID late = store("L", null, "2", DAY.plusDays(5), NOW.plusSeconds(2)).id();
        UUID early = store("E", null, "3", DAY, NOW.plusSeconds(3)).id();

        assertThat(sorted(Sort.CREATED_ASC)).containsExactly(undated, late, early);
        assertThat(sorted(Sort.CREATED_DESC)).containsExactly(early, late, undated);
        assertThat(sorted(Sort.ISSUE_DATE_ASC)).containsExactly(early, late, undated);
        assertThat(sorted(Sort.ISSUE_DATE_DESC)).containsExactly(late, early, undated);

        var second = invoices.search(new SearchCriteria(null, null, null, null, null, Sort.CREATED_ASC, 1, 2));
        assertThat(second.items()).extracting(Invoice::id).containsExactly(early);
        assertThat(second.totalItems()).isEqualTo(3);
        assertThat(second.totalPages()).isEqualTo(2);
    }

    // --- queue

    @Test
    void aClaimStartsTheInvoice() {
        Invoice invoice = enqueue(NOW);
        Job job = claimOne("$worker");
        assertThat(job.invoiceId()).isEqualTo(invoice.id());
        assertThat(job.attempts()).isEqualTo(1);
        assertThat(job.maxAttempts()).isEqualTo(5);
        assertThat(job.worker()).isEqualTo("$worker");
        assertThat(load(job).status()).isEqualTo(InvoiceStatus.PROCESSING);
        assertThat(jobs.claim(10, "other", LEASE)).isEmpty();
        assertThat(jobs.complete(job, done(job))).isTrue();
        assertThat(jobs.claim(10, "other", LEASE)).isEmpty();
        assertThat(db.jobStates()).containsExactly("DONE");
    }

    @Test
    void theOldestJobsGoFirst() {
        for (int i = 0; i < 3; i++) enqueue(NOW);
        db.setRunAfter(-60);
        Invoice newest = enqueue(NOW);
        assertThat(jobs.claim(3, "w", LEASE)).hasSize(3).extracting(Job::invoiceId).doesNotContain(newest.id());
        assertThat(claimOne("w").invoiceId()).isEqualTo(newest.id());
    }

    @Test
    void aRetryWaitsForItsDelay() {
        enqueue(NOW);
        Job job = claimOne("w");
        assertThat(jobs.retry(job, Duration.ofMinutes(1), "$IOException")).isTrue();
        assertThat(jobs.claim(1, "w", LEASE)).isEmpty();
        assertThat(jobs.backlog()).isEqualTo(new JobQueue.Backlog(1, Duration.ZERO));

        db.setRunAfter(-1);
        assertThat(claimOne("w").attempts()).isEqualTo(2);
    }

    @Test
    void aBuriedJobFailsItsInvoice() {
        enqueue(NOW);
        Job job = claimOne("w");
        assertThat(jobs.bury(job, load(job).fail("$reason", NOW), "$error")).isTrue();
        assertThat(load(job).status()).isEqualTo(InvoiceStatus.FAILED);
        assertThat(load(job).failureReason()).isEqualTo("$reason");
        assertThat(db.jobStates()).containsExactly("DEAD");
        assertThat(jobs.claim(1, "w", LEASE)).isEmpty();
    }

    @Test
    void withoutTheLeaseNothingIsWritten() {
        enqueue(NOW);
        Job lost = claimOne("same worker");
        Invoice late = done(lost);
        db.expireLeases();
        assertThat(jobs.reclaimExpired("reason")).isEmpty();
        Job current = claimOne("same worker");
        Invoice before = load(current);

        assertThat(jobs.complete(lost, late)).isFalse();
        assertThat(jobs.retry(lost, Duration.ZERO, "error")).isFalse();
        assertThat(jobs.bury(lost, before.fail("reason", NOW), "error")).isFalse();
        assertThat(load(current)).isEqualTo(before);
        assertThat(jobs.complete(current, done(current))).isTrue();
    }

    @Test
    void anExpiredLeaseReturnsTheJobUntilNoAttemptsAreLeft() {
        enqueue(NOW);
        claimOne("crashed");
        assertThat(jobs.reclaimExpired("gave up")).as("the lease is still valid").isEmpty();
        assertThat(db.jobStates()).containsExactly("RUNNING");

        db.expireLeases();
        assertThat(jobs.reclaimExpired("gave up")).isEmpty();
        assertThat(db.jobStates()).containsExactly("PENDING");

        db.setAttempts(4);
        Job last = claimOne("crashed again");
        assertThat(last.isLastAttempt()).isTrue();
        db.expireLeases();
        assertThat(jobs.reclaimExpired("gave up")).containsExactly(last.invoiceId());
        assertThat(db.jobStates()).containsExactly("DEAD");
        assertThat(load(last).status()).isEqualTo(InvoiceStatus.FAILED);
        assertThat(load(last).failureReason()).isEqualTo("gave up");
    }

    @Test
    void theBacklogTellsHowLongJobsWait() {
        assertThat(jobs.backlog()).isEqualTo(new JobQueue.Backlog(0, Duration.ZERO));
        enqueue(NOW);
        enqueue(NOW);
        db.setRunAfter(-120);
        assertThat(jobs.backlog().pending()).isEqualTo(2);
        assertThat(jobs.backlog().oldestWait()).isBetween(Duration.ofSeconds(119), Duration.ofSeconds(150));
    }

    // --- helpers

    private Invoice enqueue(Instant now) {
        UUID id = Ids.newId(now);
        String sha256 = (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", "");
        var source = new SourceFile("a.pdf", "application/pdf", 42, sha256, "ab/cd/" + sha256, "clerk", now);
        Invoice invoice = Invoice.received(id, source, now);
        jobs.enqueue(invoice);
        return invoice;
    }

    private Job claimOne(String worker) {
        var claimed = jobs.claim(1, worker, LEASE);
        assertThat(claimed).hasSize(1);
        return claimed.getFirst();
    }

    private Invoice load(Job job) {
        return invoices.findById(job.invoiceId()).orElseThrow();
    }

    private Invoice done(Job job) {
        return load(job).complete(ExtractionResult.exact(InvoiceFormat.CII, InvoiceData.EMPTY), List.of(), NOW);
    }

    private Invoice store(String supplier, String vat, String number, LocalDate issued) {
        return store(supplier, vat, number, issued, NOW);
    }

    private Invoice store(String supplier, String vat, String number, LocalDate issued, Instant created) {
        enqueue(created);
        Job job = claimOne("w");
        var data = new InvoiceData(supplier, vat, number, issued, null, "EUR", null, null, BigDecimal.TEN.setScale(2));
        assertThat(jobs.complete(job, load(job).complete(
                ExtractionResult.exact(InvoiceFormat.CII, data), List.of(), created))).isTrue();
        return load(job);
    }

    private List<UUID> search(String supplier, String number, LocalDate from, LocalDate to, InvoiceStatus status) {
        var page = invoices.search(new SearchCriteria(supplier, number, from, to, status, Sort.CREATED_ASC, 0, 20));
        assertThat(page.totalItems()).isEqualTo(page.items().size());
        return page.items().stream().map(Invoice::id).toList();
    }

    private List<UUID> sorted(Sort sort) {
        var all = new ArrayList<UUID>();
        for (int page = 0; page < 3; page++) { // one per page, so the order across pages is tested too
            invoices.search(new SearchCriteria(null, null, null, null, null, sort, page, 1)).items()
                    .forEach(invoice -> all.add(invoice.id()));
        }
        return all;
    }
}
