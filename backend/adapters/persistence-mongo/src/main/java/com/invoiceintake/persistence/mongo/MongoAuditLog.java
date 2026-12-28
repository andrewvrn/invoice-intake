package com.invoiceintake.persistence.mongo;

import com.invoiceintake.domain.model.Ids;
import com.invoiceintake.domain.port.AuditLog;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.mapping.Document;

class MongoAuditLog implements AuditLog {
    static final String COLLECTION = "audit";

    private final MongoOperations mongo;

    MongoAuditLog(MongoOperations mongo) {
        this.mongo = mongo;
    }

    @Document(COLLECTION)
    record Event(@Id UUID id, UUID invoiceId, String actor, Action action, Instant at, Map<String, String> details) {}

    @Override
    public void record(UUID invoiceId, String actor, Action action, Map<String, String> details) {
        Instant now = Instant.now();
        mongo.insert(new Event(Ids.newId(now), invoiceId, actor, action, now, details));
    }
}
