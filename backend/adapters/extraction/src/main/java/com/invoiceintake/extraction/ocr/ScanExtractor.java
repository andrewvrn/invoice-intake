package com.invoiceintake.extraction.ocr;

import com.invoiceintake.domain.model.ExtractionResult;
import com.invoiceintake.domain.model.InvoiceFormat;
import com.invoiceintake.domain.port.Document;
import com.invoiceintake.domain.port.InvoiceExtractor;
import com.invoiceintake.domain.port.OcrEngine;
import java.io.IOException;

/** Last in the chain: images. The PDF extractor also hands over PDFs that hold only pictures. */
public class ScanExtractor implements InvoiceExtractor {
    private final OcrEngine ocr;

    public ScanExtractor(OcrEngine ocr) {
        this.ocr = ocr;
    }

    @Override
    public boolean supports(Document document) {
        return document.mediaType().startsWith("image/");
    }

    @Override
    public ExtractionResult extract(Document document) throws IOException {
        var result = ocr.recognize(document);
        return new ExtractionResult(InvoiceFormat.SCAN, result.data(), result.confidence(), result.fieldConfidence());
    }
}
