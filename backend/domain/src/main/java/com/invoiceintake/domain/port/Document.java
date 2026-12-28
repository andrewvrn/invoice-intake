package com.invoiceintake.domain.port;

import java.io.IOException;
import java.io.InputStream;

/** A stored original as extractors see it. Every {@link #open()} starts from the first byte. */
public record Document(String mediaType, String sha256, long sizeBytes, Content content) {
    @FunctionalInterface
    public interface Content {
        InputStream open() throws IOException;
    }

    public InputStream open() throws IOException {
        return content.open();
    }
}
