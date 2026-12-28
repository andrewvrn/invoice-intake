package com.invoiceintake.domain.port;

import java.util.function.Supplier;

/**
 * Puts the journal entry in one transaction with the change it describes, where the database can do that.
 * MongoDB without a replica set cannot: a crash between the two loses the entry, never the change.
 * So the change always comes first, and it must be a single call to a port.
 */
public interface Transactions {
    <T> T inTransaction(Supplier<T> work);

    default void run(Runnable work) {
        inTransaction(() -> {
            work.run();
            return null;
        });
    }
}
