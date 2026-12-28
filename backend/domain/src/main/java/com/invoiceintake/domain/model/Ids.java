package com.invoiceintake.domain.model;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.UUID;

public final class Ids {
    private static final SecureRandom RANDOM = new SecureRandom();

    private Ids() {}

    /** UUIDv7 (RFC 9562): 48 bits of milliseconds, then random bits, so ids sort by creation time. */
    public static UUID newId(Instant now) {
        long msb = (now.toEpochMilli() << 16) | 0x7000L | (RANDOM.nextLong() & 0x0FFFL);
        long lsb = (RANDOM.nextLong() & 0x3FFFFFFFFFFFFFFFL) | 0x8000000000000000L;
        return new UUID(msb, lsb);
    }
}
