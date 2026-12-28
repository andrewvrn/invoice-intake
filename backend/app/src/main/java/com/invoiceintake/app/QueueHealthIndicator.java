package com.invoiceintake.app;

import com.invoiceintake.domain.port.JobQueue;
import org.springframework.boot.health.contributor.AbstractHealthIndicator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.stereotype.Component;

/** "queue" in /actuator/health: down when a ready job waits too long, so no worker is taking jobs. */
@Component
class QueueHealthIndicator extends AbstractHealthIndicator {
    private final JobQueue jobs;
    private final AppProperties properties;

    QueueHealthIndicator(JobQueue jobs, AppProperties properties) {
        super("The queue cannot be read");
        this.jobs = jobs;
        this.properties = properties;
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) {
        var backlog = jobs.backlog();
        boolean stuck = backlog.oldestWait().compareTo(properties.worker().stuckAfter()) > 0;
        (stuck ? builder.down() : builder.up())
                .withDetail("pending", backlog.pending())
                .withDetail("oldestWaitSeconds", backlog.oldestWait().toSeconds());
    }
}
