package com.invoiceintake.application;

import com.invoiceintake.domain.model.Ids;
import com.invoiceintake.domain.model.Invoice;
import com.invoiceintake.domain.model.SourceFile;
import com.invoiceintake.domain.port.AuditLog;
import com.invoiceintake.domain.port.DocumentStorage;
import com.invoiceintake.domain.port.IntakeMetrics;
import com.invoiceintake.domain.port.InvoiceRepository;
import com.invoiceintake.domain.port.JobQueue;
import com.invoiceintake.domain.port.MediaTypeDetector;
import com.invoiceintake.domain.port.Transactions;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;

/** Checks and stores the file and queues the extraction. Nothing is extracted here, so it stays fast. */
public class UploadInvoice {
    static final Set<String> ALLOWED_TYPES =
            Set.of("application/pdf", "application/xml", "image/png", "image/jpeg", "image/tiff");
    private static final int MAX_FILE_NAME = 255;

    private final InvoiceRepository invoices;
    private final JobQueue jobs;
    private final DocumentStorage storage;
    private final AuditLog audit;
    private final MediaTypeDetector detector;
    private final Transactions transactions;
    private final IntakeMetrics metrics;
    private final Clock clock;

    public UploadInvoice(InvoiceRepository invoices, JobQueue jobs, DocumentStorage storage, AuditLog audit,
            MediaTypeDetector detector, Transactions transactions, IntakeMetrics metrics, Clock clock) {
        this.invoices = invoices;
        this.jobs = jobs;
        this.storage = storage;
        this.audit = audit;
        this.detector = detector;
        this.transactions = transactions;
        this.metrics = metrics;
        this.clock = clock;
    }

    /** @param created false when the same bytes were uploaded before */
    public record Result(Invoice invoice, boolean created) {}

    public Result upload(InputStream content, String fileName, String actor) throws IOException {
        Path temp = Files.createTempFile("upload-", ".tmp");
        try {
            String sha256 = copyAndHash(content, temp);
            long size = Files.size(temp);
            if (size == 0) throw new EmptyFileException();

            String mediaType = detector.detect(temp);
            if (!ALLOWED_TYPES.contains(mediaType)) throw new UnsupportedFileTypeException(mediaType);

            var existing = invoices.findBySha256(sha256);
            if (existing.isPresent()) return new Result(existing.get(), false);

            DocumentStorage.StoredObject stored;
            try (InputStream in = Files.newInputStream(temp)) {
                stored = storage.put(in, new DocumentStorage.ObjectMetadata(sha256, size, mediaType));
            }
            // MongoDB keeps milliseconds; truncating here makes what we return equal to what we read later.
            Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
            var source = new SourceFile(cleanFileName(fileName), mediaType, size, sha256, stored.key(), actor, now);
            return save(Invoice.received(Ids.newId(now), source, now), actor);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private Result save(Invoice invoice, String actor) {
        try {
            transactions.run(() -> {
                jobs.enqueue(invoice);
                audit.record(invoice.id(), actor, AuditLog.Action.UPLOADED, Map.of());
            });
            metrics.uploaded(invoice.source().mediaType());
            return new Result(invoice, true);
        } catch (JobQueue.DuplicateFileException e) {
            // The same file was uploaded in parallel and the other request won.
            return new Result(invoices.findBySha256(invoice.source().sha256()).orElseThrow(() -> e), false);
        }
    }

    private static String copyAndHash(InputStream content, Path target) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        try (var in = new DigestInputStream(content, digest)) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /** Some clients send a full path. Control characters would break headers and logs. */
    static String cleanFileName(String raw) {
        if (raw == null) return "unnamed";
        String name = raw.substring(Math.max(raw.lastIndexOf('/'), raw.lastIndexOf('\\')) + 1)
                .replaceAll("\\p{C}", "").strip();
        if (name.isEmpty()) return "unnamed";
        return name.length() <= MAX_FILE_NAME ? name : name.substring(name.length() - MAX_FILE_NAME);
    }

    public static class EmptyFileException extends RuntimeException {
        public EmptyFileException() {
            super("The file is empty");
        }
    }

    public static class UnsupportedFileTypeException extends RuntimeException {
        public UnsupportedFileTypeException(String detected) {
            super("The content is " + detected + "; supported are XML, PDF, PNG, JPEG and TIFF");
        }
    }
}
