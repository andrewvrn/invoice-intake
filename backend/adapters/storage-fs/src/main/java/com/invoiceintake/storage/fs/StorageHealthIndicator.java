package com.invoiceintake.storage.fs;

import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.boot.health.contributor.AbstractHealthIndicator;
import org.springframework.boot.health.contributor.Health;

/** "storage" in /actuator/health: really writes a file, because a full or read-only disk still looks fine. */
class StorageHealthIndicator extends AbstractHealthIndicator {
    private final Path root;

    StorageHealthIndicator(Path root) {
        super("The storage is not writable");
        this.root = root;
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) throws Exception {
        Path probe = Files.createTempFile(root, ".health-", ".tmp");
        try {
            Files.write(probe, new byte[] {1});
        } finally {
            Files.deleteIfExists(probe);
        }
        builder.up().withDetail("freeBytes", Files.getFileStore(root).getUsableSpace());
    }
}
