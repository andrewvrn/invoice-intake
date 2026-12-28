package com.invoiceintake.extraction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.invoiceintake.domain.model.InvoiceData;
import com.invoiceintake.domain.model.InvoiceFormat;
import com.invoiceintake.domain.port.Document;
import com.invoiceintake.domain.port.PermanentExtractionException;
import com.invoiceintake.extraction.xml.PeppolUblExtractor;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PeppolUblExtractorTest {
    private final PeppolUblExtractor extractor = new PeppolUblExtractor();
    private String sample;

    @BeforeEach
    void readSample() throws IOException {
        sample = Files.readString(Path.of(System.getProperty("samples.dir"), "peppol-ubl-invoice.xml"));
    }

    @Test
    void readsAllFieldsExactly() throws IOException {
        assertThat(extractor.supports(xml(sample))).isTrue();
        var result = extractor.extract(xml(sample));

        assertThat(result.format()).isEqualTo(InvoiceFormat.PEPPOL_UBL);
        assertThat(result.confidence()).isEqualTo(1.0);
        assertThat(result.data()).isEqualTo(new InvoiceData(
                "Peeters Kantoorbenodigdheden BV", "BE0999999922", "2026-0142",
                LocalDate.of(2026, 11, 16), LocalDate.of(2026, 12, 16), "EUR",
                new BigDecimal("1200.00"), new BigDecimal("252.00"), new BigDecimal("1452.00")));
    }

    @Test
    void unwrapsThePeppolEnvelope() throws IOException {
        String envelope = "<sh:StandardBusinessDocument"
                + " xmlns:sh=\"http://www.unece.org/cefact/namespaces/StandardBusinessDocumentHeader\">"
                + "<sh:StandardBusinessDocumentHeader/>"
                + sample.substring(sample.indexOf("<Invoice")) + "</sh:StandardBusinessDocument>";
        assertThat(extractor.supports(xml(envelope))).isTrue();
        assertThat(extractor.extract(xml(envelope)).data().invoiceNumber()).isEqualTo("2026-0142");
    }

    @Test
    void takesTheVatInTheInvoiceCurrency() throws IOException {
        String twoTotals = sample.replaceFirst("<cac:TaxTotal>",
                "<cac:TaxTotal><cbc:TaxAmount currencyID=\"SEK\">2800.00</cbc:TaxAmount></cac:TaxTotal><cac:TaxTotal>");
        assertThat(extractor.extract(xml(twoTotals)).data().vat()).isEqualByComparingTo("252.00");
    }

    @Test
    void rejectsXxeAndNeverReadsTheFile(@TempDir Path dir) throws IOException {
        Path secret = Files.writeString(dir.resolve("secret.txt"), "TOP-SECRET");
        String attack = sample
                .replace("<Invoice ", "<!DOCTYPE Invoice [<!ENTITY xxe SYSTEM \"" + secret.toUri() + "\">]>\n<Invoice ")
                .replace("2026-0142", "&xxe;");
        assertThatThrownBy(() -> extractor.extract(xml(attack)))
                .isInstanceOf(PermanentExtractionException.class)
                .hasMessageContaining("DOCTYPE")
                .hasMessageNotContaining("TOP-SECRET");
    }

    @Test
    void unreadableAmountIsAPermanentError() {
        for (String bad : new String[] {"1e999999999", "12,50", "9999999999999.00"}) {
            String broken = sample.replace(">1452.00</cbc:PayableAmount>", ">" + bad + "</cbc:PayableAmount>");
            assertThatThrownBy(() -> extractor.extract(xml(broken)))
                    .isInstanceOf(PermanentExtractionException.class).hasMessageContaining("total");
        }
    }

    @Test
    void leavesOtherDocumentsToOtherExtractors() throws IOException {
        assertThat(extractor.supports(xml("<order xmlns=\"urn:x\"/>"))).isFalse();
        assertThat(extractor.supports(new Document("application/pdf", "", 0, () -> null))).isFalse();
    }

    private static Document xml(String content) {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        return new Document("application/xml", "0".repeat(64), bytes.length, () -> new ByteArrayInputStream(bytes));
    }
}
