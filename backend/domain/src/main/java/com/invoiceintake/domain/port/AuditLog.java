package com.invoiceintake.domain.port;

import java.util.Map;
import java.util.UUID;

/** Append-only journal of who did what. */
public interface AuditLog {
    enum Action { UPLOADED, VIEWED, DOWNLOADED, EXTRACTED, FAILED, REVIEWED }

    void record(UUID invoiceId, String actor, Action action, Map<String, String> details);
}
