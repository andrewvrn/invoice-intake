package com.invoiceintake.extraction.pdf;

import com.invoiceintake.domain.model.ExtractionResult;
import com.invoiceintake.domain.model.InvoiceFormat;
import com.invoiceintake.domain.port.Document;
import com.invoiceintake.domain.port.InvoiceExtractor;
import com.invoiceintake.domain.port.PermanentExtractionException;
import com.invoiceintake.extraction.xml.CiiExtractor;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;

/**
 * Every kind of PDF, best source first: embedded Factur-X XML, then the text layer, then OCR.
 * One extractor instead of three, so the file is opened once.
 */
public class PdfExtractor implements InvoiceExtractor {
    /** The figures of an invoice are on its first pages; what follows are appendices. */
    private static final int MAX_TEXT_PAGES = 20;
    /** Letters and digits on one page. A scan may still carry a stamp or a page number as text. */
    private static final int MIN_PAGE_TEXT = 50;

    private final InvoiceExtractor scans;

    public PdfExtractor(InvoiceExtractor scans) {
        this.scans = scans;
    }

    @Override
    public boolean supports(Document document) {
        return document.mediaType().equals("application/pdf");
    }

    @Override
    public ExtractionResult extract(Document document) throws IOException {
        Path file = Files.createTempFile("extract-", ".pdf");
        try {
            // Errors while reading the storage are worth a retry; errors after this line are the file's own.
            try (InputStream in = document.open()) {
                Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
            }
            var result = read(file);
            return result.isPresent() ? result.get() : scans.extract(document);
        } finally {
            Files.deleteIfExists(file);
        }
    }

    /** Empty when the PDF holds only pictures. */
    private static Optional<ExtractionResult> read(Path file) {
        // Buffers go to temporary files, so a large PDF does not fill the heap.
        try (PDDocument pdf = Loader.loadPDF(file.toFile(), "", null, null, IOUtils.createTempFileOnlyStreamCache())) {
            var xml = EmbeddedInvoice.find(pdf);
            if (xml.isPresent()) {
                return Optional.of(ExtractionResult.exact(InvoiceFormat.FACTUR_X, CiiExtractor.read(xml.get())));
            }
            return text(pdf).map(InvoiceText::read);
        } catch (InvalidPasswordException e) {
            throw new PermanentExtractionException("The PDF is protected with a password", e);
        } catch (IOException e) {
            throw new PermanentExtractionException("The PDF is damaged", e);
        }
    }

    private static Optional<String> text(PDDocument pdf) throws IOException {
        var stripper = new PDFTextStripper();
        stripper.setSortByPosition(true); // keeps a label and its amount on one line
        var text = new StringBuilder();
        boolean usable = false;
        for (int page = 1; page <= Math.min(pdf.getNumberOfPages(), MAX_TEXT_PAGES); page++) {
            stripper.setStartPage(page);
            stripper.setEndPage(page);
            String content = stripper.getText(pdf);
            usable |= content.codePoints().filter(Character::isLetterOrDigit).count() >= MIN_PAGE_TEXT;
            text.append(content).append('\n');
        }
        return usable ? Optional.of(text.toString()) : Optional.empty();
    }
}
