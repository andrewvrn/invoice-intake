package com.invoiceintake;

import java.util.List;
import org.bson.Document;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

/** What the tests need behind the ports' back: a clean start, and time travel. */
interface TestDatabase {
    void clear();

    /** States of all jobs. */
    List<String> jobStates();

    List<String> auditActions();

    String storageKey();

    /** Shifts the start time of waiting jobs from now. */
    void setRunAfter(int seconds);

    void setAttempts(int attempts);

    void expireLeases();

    @TestConfiguration
    class Beans {
        @Bean
        @Profile("!mongo")
        TestDatabase postgresTestDatabase(JdbcClient jdbc) {
            return new Postgres(jdbc);
        }

        @Bean
        @Profile("mongo")
        TestDatabase mongoTestDatabase(MongoTemplate mongo) {
            return new Mongo(mongo);
        }
    }

    record Postgres(JdbcClient jdbc) implements TestDatabase {
        @Override
        public void clear() {
            jdbc.sql("truncate audit_event, extraction_job, invoice_number, invoice").update();
        }

        @Override
        public List<String> jobStates() {
            return strings("select state from extraction_job");
        }

        @Override
        public List<String> auditActions() {
            return strings("select action from audit_event order by at, id");
        }

        @Override
        public String storageKey() {
            return strings("select storage_key from invoice").getFirst();
        }

        @Override
        public void setRunAfter(int seconds) {
            jdbc.sql("update extraction_job set run_after = now() + :seconds * interval '1 second'")
                    .param("seconds", seconds).update();
        }

        @Override
        public void setAttempts(int attempts) {
            jdbc.sql("update extraction_job set attempts = :attempts").param("attempts", attempts).update();
        }

        @Override
        public void expireLeases() {
            jdbc.sql("update extraction_job set locked_until = now() - interval '1 second' where state = 'RUNNING'").update();
        }

        private List<String> strings(String sql) {
            return jdbc.sql(sql).query(String.class).list();
        }
    }

    record Mongo(MongoTemplate mongo) implements TestDatabase {
        @Override
        public void clear() {
            // Not drop(): that would take the indexes away too.
            mongo.getCollection("invoices").deleteMany(new Document());
            mongo.getCollection("audit").deleteMany(new Document());
            mongo.getCollection("invoice_numbers").deleteMany(new Document());
        }

        @Override
        public List<String> jobStates() {
            return all("invoices", "_id").stream().map(d -> d.getEmbedded(List.of("processing", "state"), String.class)).toList();
        }

        @Override
        public List<String> auditActions() {
            return all("audit", "at").stream().map(d -> d.getString("action")).toList();
        }

        @Override
        public String storageKey() {
            return all("invoices", "_id").getFirst().getString("storageKey");
        }

        @Override
        public void setRunAfter(int seconds) {
            set("processing.runAfter", new Document("$add", List.of("$$NOW", seconds * 1000L)));
        }

        @Override
        public void setAttempts(int attempts) {
            set("processing.attempts", attempts);
        }

        @Override
        public void expireLeases() {
            set("processing.lockedUntil", new Document("$subtract", List.of("$$NOW", 1000L)));
        }

        private void set(String field, Object value) {
            mongo.getCollection("invoices").updateMany(new Document(), List.of(new Document("$set", new Document(field, value))));
        }

        private List<Document> all(String collection, String order) {
            return mongo.getCollection(collection).find().sort(new Document(order, 1)).into(new java.util.ArrayList<>());
        }
    }
}
