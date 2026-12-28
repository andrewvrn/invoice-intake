package com.invoiceintake.persistence.postgres;

import com.invoiceintake.domain.model.Ids;
import com.invoiceintake.domain.model.Invoice;
import com.invoiceintake.domain.port.Job;
import com.invoiceintake.domain.port.JobQueue;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.jdbc.core.JdbcAggregateOperations;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionOperations;

/** Queue on a table. All times come from the database clock, so workers need not agree on the time. */
class PostgresJobQueue implements JobQueue {
    /** The attempt number tells this lease from a later one held by the same worker. */
    private static final String HELD =
            " where id = :id and state = 'RUNNING' and locked_by = :worker and attempts = :attempts";

    private final JdbcClient jdbc;
    private final JdbcAggregateOperations invoices;
    private final TransactionOperations transaction;

    /** @param transaction joins the caller's transaction when there is one */
    PostgresJobQueue(JdbcClient jdbc, JdbcAggregateOperations invoices, TransactionOperations transaction) {
        this.jdbc = jdbc;
        this.invoices = invoices;
        this.transaction = transaction;
    }

    @Override
    public void enqueue(Invoice invoice) {
        transaction.executeWithoutResult(status -> {
            try {
                invoices.insert(InvoiceRow.of(invoice, null)); // a null version means "new", it is stored as 0
            } catch (DuplicateKeyException e) {
                throw new DuplicateFileException(e);
            }
            jdbc.sql("insert into extraction_job (id, invoice_id) values (:id, :invoiceId)")
                    .param("id", Ids.newId(Instant.now()))
                    .param("invoiceId", invoice.id())
                    .update();
        });
    }

    @Override
    public List<Job> claim(int batch, String worker, Duration lease) {
        return jdbc.sql("""
                        with ready as (
                          select id from extraction_job
                          where state = 'PENDING' and run_after <= now()
                          order by run_after
                          limit :batch
                          for update skip locked
                        ), claimed as (
                          update extraction_job j
                             set state = 'RUNNING', locked_by = :worker, attempts = attempts + 1,
                                 locked_until = now() + :leaseMillis * interval '1 millisecond'
                            from ready
                           where j.id = ready.id
                          returning j.id, j.invoice_id, j.attempts, j.max_attempts, j.locked_by
                        ), started as (
                          update invoice i set status = 'PROCESSING', updated_at = now(), version = version + 1
                            from claimed
                           where i.id = claimed.invoice_id
                        )
                        select * from claimed
                        """)
                .param("batch", batch)
                .param("worker", worker)
                .param("leaseMillis", lease.toMillis())
                .query((rs, n) -> new Job(rs.getObject("id", UUID.class), rs.getObject("invoice_id", UUID.class),
                        rs.getInt("attempts"), rs.getInt("max_attempts"), rs.getString("locked_by")))
                .list();
    }

    @Override
    public boolean complete(Job job, Invoice result) {
        return finish(result,
                held("update extraction_job set state = 'DONE', locked_until = null, last_error = null" + HELD, job));
    }

    @Override
    public boolean retry(Job job, Duration delay, String error) {
        return held("""
                update extraction_job
                   set state = 'PENDING', locked_until = null, last_error = :error,
                       run_after = now() + :delayMillis * interval '1 millisecond'
                """ + HELD, job)
                .param("error", error)
                .param("delayMillis", delay.toMillis())
                .update() == 1;
    }

    @Override
    public boolean bury(Job job, Invoice failed, String error) {
        return finish(failed,
                held("update extraction_job set state = 'DEAD', locked_until = null, last_error = :error" + HELD, job)
                        .param("error", error));
    }

    /** The job row decides who holds the lease; the invoice is written only after that. */
    private boolean finish(Invoice invoice, JdbcClient.StatementSpec jobUpdate) {
        return transaction.execute(status -> {
            if (jobUpdate.update() == 0) return false;
            invoices.update(InvoiceRow.of(invoice, invoice.version())); // throws when the version is stale
            return true;
        });
    }

    @Override
    public List<UUID> reclaimExpired(String failureReason) {
        jdbc.sql("""
                update extraction_job set state = 'PENDING', locked_until = null, last_error = 'lease expired'
                 where state = 'RUNNING' and locked_until < now() and attempts < max_attempts
                """).update();
        return jdbc.sql("""
                        with dead as (
                          update extraction_job set state = 'DEAD', locked_until = null, last_error = 'lease expired'
                           where state = 'RUNNING' and locked_until < now() and attempts >= max_attempts
                          returning invoice_id
                        )
                        update invoice i
                           set status = 'FAILED', failure_reason = :reason, updated_at = now(), version = version + 1
                          from dead
                         where i.id = dead.invoice_id
                        returning i.id
                        """)
                .param("reason", failureReason)
                .query(UUID.class)
                .list();
    }

    @Override
    public Backlog backlog() {
        return jdbc.sql("""
                        select count(*) as pending,
                               coalesce(extract(epoch from now() - min(run_after)), 0) as oldest_seconds
                          from extraction_job where state = 'PENDING'
                        """)
                .query((rs, n) -> new Backlog(rs.getLong("pending"),
                        Duration.ofMillis(Math.max(0, (long) (rs.getDouble("oldest_seconds") * 1000)))))
                .single();
    }

    private JdbcClient.StatementSpec held(String sql, Job job) {
        return jdbc.sql(sql).param("id", job.id()).param("worker", job.worker()).param("attempts", job.attempts());
    }
}
