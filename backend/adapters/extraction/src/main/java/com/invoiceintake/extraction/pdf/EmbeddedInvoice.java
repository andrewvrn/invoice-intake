package com.invoiceintake.extraction.pdf;

import com.invoiceintake.domain.port.PermanentExtractionException;
import com.invoiceintake.extraction.xml.CiiExtractor;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDNameTreeNode;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile;

/** The invoice XML that Factur-X and ZUGFeRD 2 attach to a PDF/A-3. */
final class EmbeddedInvoice {
    private static final Set<String> NAMES = Set.of("factur-x.xml", "zugferd-invoice.xml", "xrechnung.xml");
    private static final int MAX_BYTES = 10 * 1024 * 1024;
    private static final int MAX_DEPTH = 10;

    private EmbeddedInvoice() {}

    /** Attachments with other content, such as ZUGFeRD 1, are ignored; the text layer is read instead. */
    static Optional<byte[]> find(PDDocument pdf) throws IOException {
        for (PDComplexFileSpecification attachment : attachments(pdf)) {
            String name = attachment.getFilename();
            if (name == null || !NAMES.contains(name.toLowerCase(Locale.ROOT))) continue;
            byte[] content = read(attachment);
            if (CiiExtractor.isCii(content)) return Optional.of(content);
        }
        return Optional.empty();
    }

    private static List<PDComplexFileSpecification> attachments(PDDocument pdf) throws IOException {
        var found = new ArrayList<PDComplexFileSpecification>();
        var names = pdf.getDocumentCatalog().getNames();
        if (names != null && names.getEmbeddedFiles() != null) collect(names.getEmbeddedFiles(), found, 0);
        // PDF/A-3 also lists them as "associated files"; some writers fill only this list.
        if (pdf.getDocumentCatalog().getCOSObject().getDictionaryObject(COSName.AF) instanceof COSArray associated) {
            for (int i = 0; i < associated.size(); i++) {
                if (associated.getObject(i) instanceof COSDictionary spec) found.add(new PDComplexFileSpecification(spec));
            }
        }
        return found;
    }

    /** The depth limit protects against a tree that contains itself. */
    private static void collect(PDNameTreeNode<PDComplexFileSpecification> node,
            List<PDComplexFileSpecification> found, int depth) throws IOException {
        if (depth > MAX_DEPTH) return;
        if (node.getNames() != null) found.addAll(node.getNames().values());
        if (node.getKids() != null) {
            for (var kid : node.getKids()) collect(kid, found, depth + 1);
        }
    }

    private static byte[] read(PDComplexFileSpecification attachment) throws IOException {
        PDEmbeddedFile file = attachment.getEmbeddedFileUnicode() != null
                ? attachment.getEmbeddedFileUnicode() : attachment.getEmbeddedFile();
        if (file == null) return new byte[0];
        try (InputStream in = file.createInputStream()) {
            byte[] content = in.readNBytes(MAX_BYTES + 1);
            if (content.length > MAX_BYTES) throw new PermanentExtractionException("The XML inside the PDF is too large");
            return content;
        }
    }
}
