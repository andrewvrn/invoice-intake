package com.invoiceintake.extraction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.invoiceintake.domain.model.ExtractionResult;
import com.invoiceintake.domain.model.InvoiceData;
import com.invoiceintake.domain.model.InvoiceFormat;
import com.invoiceintake.domain.port.Document;
import com.invoiceintake.domain.port.PermanentExtractionException;
import com.invoiceintake.extraction.ocr.FakeOcrEngine;
import com.invoiceintake.extraction.ocr.ScanExtractor;
import com.invoiceintake.extraction.pdf.PdfExtractor;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Map;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The PDFs are made here, so every test shows the text it reads. A tab puts the rest in a second column. */
class PdfExtractorTest {
    private static final double REVIEW_THRESHOLD = 0.85;

    private final PdfExtractor extractor =
            new PdfExtractor(new ScanExtractor(new FakeOcrEngine(Duration.ZERO, Duration.ZERO)));

    @Test
    void readsAFrenchInvoice() throws IOException {
        var result = extract(pdf("""
                Papeterie Fictive SRL
                Rue de l'Exemple 1, 1000 Bruxelles
                TVA BE 0999.999.922
                Facturé à :
                Société Client SA
                TVA BE 0999.999.823
                N° de facture : FA/2026-118
                Date de facture : 16 novembre 2026
                Date d'échéance : 16/12/2026
                Description\tQté Prix Montant
                Papier A4\t40 30,00 1.200,00
                Total HT\t1.200,00 €
                TVA 21 %\t252,00 €
                Total TTC\t1.452,00 €
                """));
        assertThat(result.format()).isEqualTo(InvoiceFormat.PDF_TEXT);
        assertThat(result.data()).isEqualTo(new InvoiceData("Papeterie Fictive SRL", "BE0999999922", "FA/2026-118",
                LocalDate.of(2026, 11, 16), LocalDate.of(2026, 12, 16), "EUR",
                new BigDecimal("1200.00"), new BigDecimal("252.00"), new BigDecimal("1452.00")));
        assertThat(result.confidence()).isBetween(REVIEW_THRESHOLD, 0.99);
        assertThat(result.fieldConfidence()).containsKeys("supplierName", "invoiceNumber", "issueDate", "total");
    }

    @Test
    void readsADutchInvoiceWithTwoVatRates() throws IOException {
        var data = extract(pdf("""
                Voorbeeld Drukkerij BV\tFACTUUR
                BTW-nummer: BE0999999922
                Klant: Fictieve Klant NV
                Factuurnummer: 2026-0142\tFactuurdatum: 16-11-2026
                Vervaldatum: 16-12-2026
                Totaal excl. BTW\t1 100,00 EUR
                BTW 6%\t6,00 EUR
                BTW 21% over 1 000,00\t210,00 EUR
                Totaal incl. BTW\t1 316,00 EUR
                """)).data();
        assertThat(data).isEqualTo(new InvoiceData("Voorbeeld Drukkerij BV", "BE0999999922", "2026-0142",
                LocalDate.of(2026, 11, 16), LocalDate.of(2026, 12, 16), "EUR",
                new BigDecimal("1100.00"), new BigDecimal("216.00"), new BigDecimal("1316.00")));
    }

    @Test
    void readsAnEnglishInvoiceWithEverythingOnOneLine() throws IOException {
        var data = extract(pdf("""
                Supplier: Demo Logistics\tCustomer: Sample Buyer Ltd
                Invoice number: INV-77
                Invoice date: November 6, 2026\tDue date: 2026-12-06
                Subtotal: 1,200.00\tVAT (21%): 252.00\tAmount due: EUR 1,452.00
                Thank you for your business and see you next time.
                """)).data();
        assertThat(data).isEqualTo(new InvoiceData("Demo Logistics", null, "INV-77",
                LocalDate.of(2026, 11, 6), LocalDate.of(2026, 12, 6), "EUR",
                new BigDecimal("1200.00"), new BigDecimal("252.00"), new BigDecimal("1452.00")));
    }

    @Test
    void aGuessedFieldPushesTheInvoiceBelowTheReviewThreshold() throws IOException {
        var result = extract(pdf("""
                Voorbeeld Drukkerij BV, Voorbeeldstraat 1, 9000 Gent
                Factuurnummer\tFactuurdatum
                2026-0142\t16-11-2026
                Totaal\t1.452,00 EUR
                """));
        assertThat(result.data().invoiceNumber()).isEqualTo("2026-0142");
        assertThat(result.data().total()).isEqualByComparingTo("1452.00");
        assertThat(result.confidence()).isLessThan(REVIEW_THRESHOLD);
    }

    @Test
    void whatIsNotThereStaysEmpty() throws IOException {
        var result = extract(pdf("""
                General terms and conditions of a company that does not exist.
                The total liability is limited to 100 % of the price. Date: 45/13/2026
                """));
        assertThat(result.data()).isEqualTo(InvoiceData.EMPTY);
        assertThat(result.confidence()).isZero();
    }

    enum Attachment { NAME_TREE, ASSOCIATED_FILES }

    @ParameterizedTest
    @EnumSource
    void theEmbeddedXmlWinsOverTheText(Attachment attachment) throws IOException {
        byte[] facturX = facturX(attachment, "factur-x.xml", CiiExtractorTest.sample());
        var result = extract(facturX);
        assertThat(result.format()).isEqualTo(InvoiceFormat.FACTUR_X);
        assertThat(result.confidence()).isEqualTo(1.0);
        assertThat(result.data()).isEqualTo(CiiExtractorTest.EXPECTED);
    }

    @Test
    void anotherAttachmentIsNotTheInvoice() throws IOException {
        String xml = CiiExtractorTest.sample();
        assertThat(extract(facturX(Attachment.NAME_TREE, "order.xml", xml)).format()).isEqualTo(InvoiceFormat.PDF_TEXT);
        assertThat(extract(facturX(Attachment.NAME_TREE, "factur-x.xml", "not xml")).format())
                .isEqualTo(InvoiceFormat.PDF_TEXT);
    }

    @Test
    void rejectsXxeInTheEmbeddedXml() throws IOException {
        String attack = CiiExtractorTest.sample().replace("<rsm:CrossIndustryInvoice ",
                "<!DOCTYPE x [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]>\n<rsm:CrossIndustryInvoice ");
        byte[] pdf = facturX(Attachment.NAME_TREE, "factur-x.xml", attack);
        assertThatThrownBy(() -> extract(pdf))
                .isInstanceOf(PermanentExtractionException.class).hasMessageContaining("DOCTYPE");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "Page 1 of 1"})
    void aPdfWithoutUsefulTextGoesToOcr(String text) throws IOException {
        assertThat(extract(pdf(text)).format()).isEqualTo(InvoiceFormat.SCAN);
    }

    @Test
    void aPasswordIsAPermanentErrorWithAClearReason() throws IOException {
        byte[] locked = write(document -> {
            document.addPage(new PDPage());
            document.protect(new StandardProtectionPolicy("owner", "user", new AccessPermission()));
        });
        assertThatThrownBy(() -> extract(locked))
                .isInstanceOf(PermanentExtractionException.class).hasMessageContaining("password");
    }

    @Test
    void aDamagedPdfIsAPermanentError() throws IOException {
        byte[] damaged = "%PDF-1.7\nthis is not a PDF".getBytes();
        assertThatThrownBy(() -> extract(damaged))
                .isInstanceOf(PermanentExtractionException.class).hasMessageContaining("damaged");
    }

    @Test
    void anUnreadableStorageIsNotBlamedOnTheFile() {
        var document = new Document("application/pdf", "0".repeat(64), 1, () -> {
            throw new IOException("disk is gone");
        });
        assertThatThrownBy(() -> extractor.extract(document)).isInstanceOf(IOException.class);
    }

    private ExtractionResult extract(byte[] pdf) throws IOException {
        var document = new Document("application/pdf", "0".repeat(64), pdf.length, () -> new ByteArrayInputStream(pdf));
        assertThat(extractor.supports(document)).isTrue();
        return extractor.extract(document);
    }

    private static byte[] pdf(String text) throws IOException {
        return write(document -> addText(document, text));
    }

    private static byte[] facturX(Attachment attachment, String name, String xml) throws IOException {
        return write(document -> {
            addText(document, "Another text that would give another result if anyone read it instead of the XML.");
            var file = new PDEmbeddedFile(document, new ByteArrayInputStream(xml.getBytes()), COSName.FLATE_DECODE);
            var spec = new PDComplexFileSpecification();
            spec.setFile(name);
            spec.setFileUnicode(name);
            spec.setEmbeddedFile(file);
            var catalog = document.getDocumentCatalog();
            if (attachment == Attachment.ASSOCIATED_FILES) {
                var associated = new COSArray();
                associated.add(spec);
                catalog.getCOSObject().setItem(COSName.AF, associated);
            } else {
                var leaf = new PDEmbeddedFilesNameTreeNode();
                leaf.setNames(Map.of(name, spec));
                var root = new PDEmbeddedFilesNameTreeNode();
                root.setKids(Arrays.asList(leaf));
                var names = new PDDocumentNameDictionary(catalog);
                names.setEmbeddedFiles(root);
                catalog.setNames(names);
            }
        });
    }

    private static void addText(PDDocument document, String text) throws IOException {
        var page = new PDPage();
        document.addPage(page);
        try (var content = new PDPageContentStream(document, page)) {
            float y = 740;
            for (String line : text.lines().toList()) {
                float x = 50;
                for (String cell : line.split("\t")) {
                    content.beginText();
                    content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 9);
                    content.newLineAtOffset(x, y);
                    content.showText(cell);
                    content.endText();
                    x += 200;
                }
                y -= 16;
            }
        }
    }

    private interface Content {
        void addTo(PDDocument document) throws IOException;
    }

    private static byte[] write(Content content) throws IOException {
        try (var document = new PDDocument(); var out = new ByteArrayOutputStream()) {
            content.addTo(document);
            document.save(out);
            return out.toByteArray();
        }
    }
}
