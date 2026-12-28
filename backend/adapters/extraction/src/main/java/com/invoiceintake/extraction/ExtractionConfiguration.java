package com.invoiceintake.extraction;

import com.invoiceintake.domain.port.InvoiceExtractor;
import com.invoiceintake.domain.port.MediaTypeDetector;
import com.invoiceintake.domain.port.OcrEngine;
import com.invoiceintake.extraction.ocr.FakeOcrEngine;
import com.invoiceintake.extraction.ocr.ScanExtractor;
import com.invoiceintake.extraction.pdf.PdfExtractor;
import com.invoiceintake.extraction.xml.CiiExtractor;
import com.invoiceintake.extraction.xml.PeppolUblExtractor;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

/** The order of the chain: exact formats first, OCR last. */
@Configuration
class ExtractionConfiguration {
    @Bean
    MediaTypeDetector mediaTypeDetector() {
        return new TikaMediaTypeDetector();
    }

    @Bean
    @Order(10)
    InvoiceExtractor peppolUblExtractor() {
        return new PeppolUblExtractor();
    }

    @Bean
    @Order(20)
    InvoiceExtractor ciiExtractor() {
        return new CiiExtractor();
    }

    @Bean
    @Order(30)
    InvoiceExtractor pdfExtractor(OcrEngine ocr) {
        return new PdfExtractor(new ScanExtractor(ocr));
    }

    @Bean
    @Order(100)
    InvoiceExtractor scanExtractor(OcrEngine ocr) {
        return new ScanExtractor(ocr);
    }

    @Bean
    OcrEngine ocrEngine(
            @Value("${app.extraction.fake-ocr.min-delay}") Duration min,
            @Value("${app.extraction.fake-ocr.max-delay}") Duration max) {
        return new FakeOcrEngine(min, max);
    }
}
