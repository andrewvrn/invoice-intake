package com.invoiceintake.app;

import com.invoiceintake.domain.model.InvoiceFormat;
import com.invoiceintake.domain.model.InvoiceStatus;
import com.invoiceintake.domain.port.IntakeMetrics;
import com.invoiceintake.domain.port.JobQueue;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.function.ToDoubleFunction;
import org.springframework.stereotype.Component;

/** Tags have few fixed values: ids, names and amounts never become metrics. */
@Component
class MicrometerIntakeMetrics implements IntakeMetrics {
    private final MeterRegistry registry;
    private final Counter needsReview;
    private final Counter dead;

    MicrometerIntakeMetrics(MeterRegistry registry, JobQueue jobs) {
        this.registry = registry;
        // Registered at start, so an alert sees 0 and not a missing series.
        this.needsReview = Counter.builder("invoices.needs_review")
                .description("Invoices sent to manual review").register(registry);
        this.dead = Counter.builder("jobs.dead")
                .description("Jobs given up, their invoices are FAILED").register(registry);
        gauge(jobs, "jobs.pending", "Jobs waiting for a worker or a retry", null, JobQueue.Backlog::pending);
        gauge(jobs, "jobs.oldest.age", "How long the oldest ready job has waited", "seconds",
                backlog -> backlog.oldestWait().toMillis() / 1000.0);
    }

    private void gauge(JobQueue jobs, String name, String description, String unit,
            ToDoubleFunction<JobQueue.Backlog> value) {
        // Read when Prometheus asks: one cheap query on a partial index.
        Gauge.builder(name, jobs, queue -> value.applyAsDouble(queue.backlog()))
                .description(description).baseUnit(unit).register(registry);
    }

    @Override
    public void uploaded(String mediaType) {
        registry.counter("invoices.uploaded", "type", mediaType).increment();
    }

    @Override
    public void extracted(InvoiceFormat format, InvoiceStatus status, Duration duration) {
        registry.timer("extraction.duration", "format", format.name(), "result", status.name()).record(duration);
        if (status == InvoiceStatus.NEEDS_REVIEW) needsReview.increment();
    }

    @Override
    public void jobBuried() {
        dead.increment();
    }
}
