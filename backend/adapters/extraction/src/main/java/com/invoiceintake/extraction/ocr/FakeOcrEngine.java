package com.invoiceintake.extraction.ocr;

import com.invoiceintake.domain.model.InvoiceData;
import com.invoiceintake.domain.port.Document;
import com.invoiceintake.domain.port.OcrEngine;
import com.invoiceintake.domain.port.RetryableExtractionException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * NOT real recognition: it waits like an OCR service and returns made-up data. The file hash is the seed,
 * so the same scan always gives the same result. About one scan in four gets a low confidence.
 */
public class FakeOcrEngine implements OcrEngine {
    private static final List<String> SUPPLIERS =
            List.of("Voorbeeld Drukkerij BV", "Papeterie Fictive SRL", "Demo Logistics NV", "Exemple Services SA");
    private static final BigDecimal VAT_RATE = new BigDecimal("0.21");

    private final Duration minDelay;
    private final Duration maxDelay;

    public FakeOcrEngine(Duration minDelay, Duration maxDelay) {
        this.minDelay = minDelay;
        this.maxDelay = maxDelay;
    }

    @Override
    public OcrResult recognize(Document document) {
        var random = new Random(Long.parseUnsignedLong(document.sha256().substring(0, 16), 16));
        pause(random);

        var net = BigDecimal.valueOf(random.nextInt(5_000, 500_000), 2);
        var vat = net.multiply(VAT_RATE).setScale(2, RoundingMode.HALF_UP);
        var issued = LocalDate.of(2026, 1, 1).plusDays(random.nextInt(300));
        var data = new InvoiceData(
                SUPPLIERS.get(random.nextInt(SUPPLIERS.size())),
                belgianVat(random.nextInt(9_000_000, 10_000_000)),
                "SCAN-" + document.sha256().substring(0, 8).toUpperCase(),
                issued, issued.plusDays(30), "EUR", net, vat, net.add(vat));

        boolean poorScan = random.nextInt(4) == 0;
        double confidence = poorScan ? random.nextDouble(0.55, 0.80) : random.nextDouble(0.90, 0.99);
        return new OcrResult(data, confidence, Map.of("invoiceNumber", confidence, "total", confidence));
    }

    private static String belgianVat(int base) {
        return "BE0%d%02d".formatted(base, 97 - base % 97);
    }

    private void pause(Random random) {
        long spread = maxDelay.minus(minDelay).toMillis();
        try {
            Thread.sleep(minDelay.toMillis() + (spread > 0 ? random.nextLong(spread) : 0));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RetryableExtractionException("Interrupted while waiting for OCR", e);
        }
    }
}
