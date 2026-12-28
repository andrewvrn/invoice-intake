package com.invoiceintake.app;

import com.invoiceintake.application.ExtractionWorker;
import com.invoiceintake.application.InvoiceQueries;
import com.invoiceintake.application.ProcessInvoice;
import com.invoiceintake.application.UploadInvoice;
import com.invoiceintake.domain.port.AuditLog;
import com.invoiceintake.domain.port.DocumentStorage;
import com.invoiceintake.domain.port.IntakeMetrics;
import com.invoiceintake.domain.port.InvoiceExtractor;
import com.invoiceintake.domain.port.InvoiceRepository;
import com.invoiceintake.domain.port.JobQueue;
import com.invoiceintake.domain.port.MediaTypeDetector;
import com.invoiceintake.domain.port.Transactions;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Puts the use cases together with whatever adapters are active. The use cases themselves know no Spring. */
@Configuration
class ApplicationConfiguration {
    @Bean
    Clock clock(AppProperties properties) {
        return Clock.system(properties.timezone());
    }

    @Bean
    UploadInvoice uploadInvoice(InvoiceRepository invoices, JobQueue jobs, DocumentStorage storage, AuditLog audit,
            MediaTypeDetector detector, Transactions transactions, IntakeMetrics metrics, Clock clock) {
        return new UploadInvoice(invoices, jobs, storage, audit, detector, transactions, metrics, clock);
    }

    @Bean
    InvoiceQueries invoiceQueries(InvoiceRepository invoices, DocumentStorage storage, AuditLog audit) {
        return new InvoiceQueries(invoices, storage, audit);
    }

    @Bean
    ProcessInvoice processInvoice(InvoiceRepository invoices, JobQueue jobs, DocumentStorage storage, AuditLog audit,
            Transactions transactions, List<InvoiceExtractor> extractors, AppProperties properties,
            IntakeMetrics metrics, Clock clock) {
        return new ProcessInvoice(invoices, jobs, storage, audit, transactions, extractors,
                properties.extraction().reviewThreshold(), properties.extraction().timeout(), metrics, clock);
    }

    /** Spring calls close() on shutdown, before it closes the data source. */
    @Bean
    ExtractionWorker extractionWorker(ProcessInvoice processInvoice, AppProperties properties) {
        var worker = properties.worker();
        return new ExtractionWorker(processInvoice, "worker-" + UUID.randomUUID(),
                worker.batchSize(), worker.lease(), worker.shutdownTimeout());
    }
}
