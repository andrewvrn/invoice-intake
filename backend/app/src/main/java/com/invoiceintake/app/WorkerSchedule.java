package com.invoiceintake.app;

import com.invoiceintake.application.ExtractionWorker;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** With app.worker.enabled=false the same image runs as an API only. */
@Configuration
@EnableScheduling
@ConditionalOnBooleanProperty("app.worker.enabled")
class WorkerSchedule {
    private final ExtractionWorker worker;

    WorkerSchedule(ExtractionWorker worker) {
        this.worker = worker;
    }

    @Scheduled(fixedDelayString = "${app.worker.poll-interval}")
    void poll() {
        worker.poll();
    }

    @Scheduled(fixedDelayString = "${app.worker.reclaim-interval}")
    void reclaimExpired() {
        worker.reclaimExpired();
    }
}
