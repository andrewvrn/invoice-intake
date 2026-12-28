package com.invoiceintake.persistence.postgres;

import com.invoiceintake.domain.model.Ids;
import com.invoiceintake.domain.port.AuditLog;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

class PostgresAuditLog implements AuditLog {
    private final JdbcClient jdbc;
    private final JsonMapper json;

    PostgresAuditLog(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void record(UUID invoiceId, String actor, Action action, Map<String, String> details) {
        jdbc.sql("""
                        insert into audit_event (id, invoice_id, actor, action, details)
                        values (:id, :invoiceId, :actor, :action, cast(:details as jsonb))
                        """)
                .param("id", Ids.newId(Instant.now()))
                .param("invoiceId", invoiceId)
                .param("actor", actor)
                .param("action", action.name())
                .param("details", json.writeValueAsString(details))
                .update();
    }
}
