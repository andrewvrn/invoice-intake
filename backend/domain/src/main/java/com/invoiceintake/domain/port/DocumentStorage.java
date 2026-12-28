package com.invoiceintake.domain.port;

import java.io.IOException;
import java.io.InputStream;

/** Write-once storage; the key is derived from the content hash. */
public interface DocumentStorage {
    /** Storing the same content again is a no-op that returns the same key. */
    StoredObject put(InputStream content, ObjectMetadata metadata) throws IOException;

    InputStream open(String key) throws IOException;

    boolean exists(String key);

    record ObjectMetadata(String sha256, long sizeBytes, String mediaType) {}

    record StoredObject(String key, long sizeBytes, String sha256) {}
}
