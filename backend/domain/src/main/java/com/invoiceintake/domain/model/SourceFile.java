package com.invoiceintake.domain.model;

import java.time.Instant;

/** The uploaded original. {@code fileName} is only for display and is never used as a path. */
public record SourceFile(
        String fileName,
        String mediaType,
        long sizeBytes,
        String sha256,
        String storageKey,
        String uploadedBy,
        Instant uploadedAt) {}
