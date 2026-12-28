package com.invoiceintake.domain.port;

import com.invoiceintake.domain.model.InvoiceData;
import java.io.IOException;
import java.util.Map;

/** Reads invoice fields from an image. Real engines: Tesseract, Document AI, a vision model. */
public interface OcrEngine {
    OcrResult recognize(Document document) throws IOException;

    record OcrResult(InvoiceData data, double confidence, Map<String, Double> fieldConfidence) {}
}
