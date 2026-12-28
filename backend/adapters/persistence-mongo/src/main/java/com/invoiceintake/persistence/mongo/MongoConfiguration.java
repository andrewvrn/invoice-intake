package com.invoiceintake.persistence.mongo;

import com.invoiceintake.domain.port.AuditLog;
import com.invoiceintake.domain.port.InvoiceRepository;
import com.invoiceintake.domain.port.JobQueue;
import com.invoiceintake.domain.port.Transactions;
import java.util.function.Supplier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.index.Index;

@Configuration
@Profile("mongo")
class MongoConfiguration {
    @Bean
    InvoiceRepository invoiceRepository(MongoOperations mongo) {
        return new MongoInvoiceRepository(mongo);
    }

    /** Creates the indexes first: without the unique one, two parallel uploads would store the same file twice. */
    @Bean
    JobQueue jobQueue(MongoOperations mongo) {
        var invoices = mongo.indexOps(InvoiceDocument.COLLECTION);
        invoices.createIndex(new Index("fileSha256", Direction.ASC).unique());
        // Not unique on purpose: a duplicate goes to review instead of failing the write.
        invoices.createIndex(new Index("supplierVat", Direction.ASC).on("invoiceNumberKey", Direction.ASC));
        invoices.createIndex(new Index("invoiceNumberKey", Direction.ASC));
        invoices.createIndex(new Index("issueDate", Direction.ASC));
        invoices.createIndex(new Index("createdAt", Direction.ASC).on("_id", Direction.ASC));
        invoices.createIndex(new Index("processing.state", Direction.ASC).on("processing.runAfter", Direction.ASC));
        return new MongoJobQueue(mongo);
    }

    @Bean
    AuditLog auditLog(MongoOperations mongo) {
        mongo.indexOps(MongoAuditLog.COLLECTION)
                .createIndex(new Index("invoiceId", Direction.ASC).on("at", Direction.ASC));
        return new MongoAuditLog(mongo);
    }

    /** No transactions here, see {@link Transactions}: the invoice with its job is one document. */
    @Bean
    Transactions transactions() {
        return new Transactions() {
            @Override
            public <T> T inTransaction(Supplier<T> work) {
                return work.get();
            }
        };
    }
}
