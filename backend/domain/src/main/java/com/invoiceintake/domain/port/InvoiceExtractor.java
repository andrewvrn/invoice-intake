package com.invoiceintake.domain.port;

import com.invoiceintake.domain.model.ExtractionResult;
import java.io.IOException;

/** One document format. The first extractor that supports the document wins. */
public interface InvoiceExtractor {
    boolean supports(Document document) throws IOException;

    ExtractionResult extract(Document document) throws IOException;
}
