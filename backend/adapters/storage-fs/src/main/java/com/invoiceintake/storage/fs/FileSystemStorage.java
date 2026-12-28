package com.invoiceintake.storage.fs;

import com.invoiceintake.domain.port.DocumentStorage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Pattern;

/** Files under {@code ab/cd/<sha256>}. A reader sees either the whole file or none. */
class FileSystemStorage implements DocumentStorage {
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern KEY = Pattern.compile("[0-9a-f]{2}/[0-9a-f]{2}/[0-9a-f]{64}");

    private final Path root;

    FileSystemStorage(Path root) throws IOException {
        this.root = Files.createDirectories(root).toRealPath();
    }

    @Override
    public StoredObject put(InputStream content, ObjectMetadata metadata) throws IOException {
        String sha256 = metadata.sha256();
        if (!SHA256.matcher(sha256).matches()) throw new IllegalArgumentException("Not a SHA-256 hash");
        String key = sha256.substring(0, 2) + "/" + sha256.substring(2, 4) + "/" + sha256;
        Path target = resolve(key);
        if (Files.exists(target)) return new StoredObject(key, Files.size(target), sha256);

        Files.createDirectories(target.getParent());
        Path temp = Files.createTempFile(target.getParent(), ".incoming-", ".tmp");
        try {
            MessageDigest digest = sha256();
            try (var in = new DigestInputStream(content, digest)) {
                Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
            }
            if (!HexFormat.of().formatHex(digest.digest()).equals(sha256)) {
                throw new IOException("The stored bytes do not match the expected hash");
            }
            try (var channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                channel.force(true); // the database must not point to a file that a power cut could lose
            }
            temp.toFile().setReadOnly();
            // Two uploads of the same file may get here together; both write the same bytes.
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temp);
        }
        return new StoredObject(key, Files.size(target), sha256);
    }

    @Override
    public InputStream open(String key) throws IOException {
        return Files.newInputStream(resolve(key));
    }

    @Override
    public boolean exists(String key) {
        return Files.isRegularFile(resolve(key));
    }

    private Path resolve(String key) {
        if (!KEY.matcher(key).matches()) throw new IllegalArgumentException("Not a storage key");
        return root.resolve(key);
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
