package com.invoiceintake.persistence.mongo;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import com.invoiceintake.domain.model.Invoice;
import com.invoiceintake.domain.model.InvoiceStatus;
import com.invoiceintake.domain.port.Job;
import com.invoiceintake.domain.port.JobQueue;
import com.invoiceintake.persistence.mongo.InvoiceDocument.Processing;
import com.invoiceintake.persistence.mongo.InvoiceDocument.State;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.mongodb.client.model.UpdateOptions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bson.Document;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.query.Criteria;

/**
 * The job is the "processing" part of the invoice document. A write to one document is atomic, so the queue
 * needs neither transactions nor a replica set.
 *
 * <p>Updates that depend on the time are written as pipelines, because only there the server's own clock
 * ($$NOW) is available. In a pipeline a string that starts with $ is a field path, hence {@link #literal}.
 */
class MongoJobQueue implements JobQueue {
    private static final int MAX_ATTEMPTS = 5;

    private final MongoOperations mongo;

    MongoJobQueue(MongoOperations mongo) {
        this.mongo = mongo;
    }

    @Override
    public void enqueue(Invoice invoice) {
        var job = new Processing(State.PENDING, 0, MAX_ATTEMPTS, null, null, null, null);
        var document = new Document();
        mongo.getConverter().write(InvoiceDocument.of(invoice, 0, job), document);
        // An upsert and not an insert, only to take runAfter from the server's clock. The id is always new.
        var pipeline = List.of(
                new Document("$replaceWith", literal(document)),
                set(new Document("processing.runAfter", "$$NOW")));
        try {
            mongo.execute(InvoiceDocument.COLLECTION, collection -> collection.updateOne(
                    new Document("_id", invoice.id()), pipeline, new UpdateOptions().upsert(true)));
        } catch (DuplicateKeyException e) {
            throw new DuplicateFileException(e);
        }
    }

    @Override
    public List<Job> claim(int batch, String worker, Duration lease) {
        var jobs = new ArrayList<Job>();
        while (jobs.size() < batch) {
            Job job = claimOne(worker, lease);
            if (job == null) break;
            jobs.add(job);
        }
        return jobs;
    }

    /** findAndModify: two workers can never get the same document in state PENDING. */
    private Job claimOne(String worker, Duration lease) {
        var ready = new Document("processing.state", State.PENDING.name())
                .append("$expr", new Document("$lte", List.of("$processing.runAfter", "$$NOW")));
        var update = set(new Document("processing.state", State.RUNNING.name())
                .append("processing.attempts", plusOne("$processing.attempts"))
                .append("processing.lockedBy", literal(worker))
                .append("processing.lockedUntil", inFuture(lease))
                .append("status", InvoiceStatus.PROCESSING.name())
                .append("updatedAt", "$$NOW")
                .append("version", plusOne("$version")));
        var options = new FindOneAndUpdateOptions()
                .sort(new Document("processing.runAfter", 1))
                .returnDocument(ReturnDocument.AFTER);
        Document found = mongo.execute(InvoiceDocument.COLLECTION,
                collection -> collection.findOneAndUpdate(ready, List.of(update), options));
        if (found == null) return null;
        var processing = mongo.getConverter().read(InvoiceDocument.class, found).processing();
        UUID id = found.get("_id", UUID.class);
        return new Job(id, id, processing.attempts(), processing.maxAttempts(), worker);
    }

    @Override
    public boolean complete(Job job, Invoice result) {
        return finish(job, result, State.DONE, null);
    }

    @Override
    public boolean bury(Job job, Invoice failed, String error) {
        return finish(job, failed, State.DEAD, error);
    }

    private boolean finish(Job job, Invoice invoice, State state, String error) {
        var processing = new Processing(state, job.attempts(), job.maxAttempts(), null, job.worker(), null, error);
        return mongo.replace(query(held(job).and("version").is(invoice.version())),
                InvoiceDocument.of(invoice, invoice.version() + 1, processing)).getModifiedCount() == 1;
    }

    @Override
    public boolean retry(Job job, Duration delay, String error) {
        var update = set(new Document("processing.state", State.PENDING.name())
                .append("processing.runAfter", inFuture(delay))
                .append("processing.lockedUntil", null)
                .append("processing.lastError", literal(error)));
        return mongo.execute(InvoiceDocument.COLLECTION,
                collection -> collection.updateOne(heldFilter(job), List.of(update))).getModifiedCount() == 1;
    }

    @Override
    public List<UUID> reclaimExpired(String failureReason) {
        var expired = new Document("processing.state", State.RUNNING.name());
        var late = new Document("$lt", List.of("$processing.lockedUntil", "$$NOW"));
        var noAttemptsLeft = new Document("$gte", List.of("$processing.attempts", "$processing.maxAttempts"));

        var again = set(new Document("processing.state", State.PENDING.name())
                .append("processing.lockedUntil", null)
                .append("processing.lastError", "lease expired"));
        mongo.execute(InvoiceDocument.COLLECTION, collection -> collection.updateMany(
                new Document(expired).append("$expr",
                        new Document("$and", List.of(late, new Document("$not", List.of(noAttemptsLeft))))),
                List.of(again)));

        // One by one, because an update of many documents does not say which ones it changed.
        var dead = new Document(expired).append("$expr", new Document("$and", List.of(late, noAttemptsLeft)));
        var bury = set(new Document("processing.state", State.DEAD.name())
                .append("processing.lockedUntil", null)
                .append("processing.lastError", "lease expired")
                .append("status", InvoiceStatus.FAILED.name())
                .append("failureReason", literal(failureReason))
                .append("updatedAt", "$$NOW")
                .append("version", plusOne("$version")));
        var buried = new ArrayList<UUID>();
        while (true) {
            Document found = mongo.execute(InvoiceDocument.COLLECTION,
                    collection -> collection.findOneAndUpdate(dead, List.of(bury)));
            if (found == null) return buried;
            buried.add(found.get("_id", UUID.class));
        }
    }

    @Override
    public Backlog backlog() {
        var pipeline = List.of(
                new Document("$match", new Document("processing.state", State.PENDING.name())),
                new Document("$group", new Document("_id", null)
                        .append("pending", new Document("$sum", 1))
                        .append("oldest", new Document("$min", "$processing.runAfter"))),
                set(new Document("waitMillis", new Document("$subtract", List.of("$$NOW", "$oldest")))));
        Document result = mongo.execute(InvoiceDocument.COLLECTION, collection -> collection.aggregate(pipeline).first());
        if (result == null) return new Backlog(0, Duration.ZERO);
        return new Backlog(result.get("pending", Number.class).longValue(),
                Duration.ofMillis(Math.max(0, result.get("waitMillis", Number.class).longValue())));
    }

    /** The attempt number tells this lease from a later one held by the same worker. */
    private static Criteria held(Job job) {
        return where("id").is(job.invoiceId())
                .and("processing.state").is(State.RUNNING)
                .and("processing.lockedBy").is(job.worker())
                .and("processing.attempts").is(job.attempts());
    }

    private static Document heldFilter(Job job) {
        return new Document("_id", job.invoiceId())
                .append("processing.state", State.RUNNING.name())
                .append("processing.lockedBy", job.worker())
                .append("processing.attempts", job.attempts());
    }

    private static Document set(Document fields) {
        return new Document("$set", fields);
    }

    private static Document plusOne(String field) {
        return new Document("$add", List.of(field, 1));
    }

    private static Document inFuture(Duration delay) {
        return new Document("$add", List.of("$$NOW", delay.toMillis()));
    }

    private static Document literal(Object value) {
        return new Document("$literal", value);
    }
}
