package com.invoiceintake.domain.port;

import java.util.UUID;

/**
 * A claimed extraction job.
 *
 * @param attempts number of this attempt, starting at 1; together with {@code worker} it proves who holds the lease
 */
public record Job(UUID id, UUID invoiceId, int attempts, int maxAttempts, String worker) {
    public boolean isLastAttempt() {
        return attempts >= maxAttempts;
    }
}
