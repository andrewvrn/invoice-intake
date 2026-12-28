package com.invoiceintake.extraction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.invoiceintake.domain.model.InvoiceData;
import com.invoiceintake.domain.model.InvoiceFormat;
import com.invoiceintake.domain.port.Document;
import com.invoiceintake.domain.port.PermanentExtractionException;
import com.invoiceintake.domain.rules.VatNumbers;
import com.invoiceintake.extraction.xml.CiiExtractor;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CiiExtractorTest {
    static final InvoiceData EXPECTED = new InvoiceData(
            "Imprimerie Fictive SARL", "FR96999999994", "FA-2026-0087",
            LocalDate.of(2026, 11, 2), LocalDate.of(2026, 12, 2), "EUR",
            new BigDecimal("800.00"), new BigDecimal("160.00"), new BigDecimal("960.00"));

    private final CiiExtractor extractor = new CiiExtractor();
    private String sample;

    static String sample() throws IOException {
        return Files.readString(Path.of(System.getProperty("samples.dir"), "cii-invoice.xml"));
    }

    @BeforeEach
    void readSample() throws IOException {
        sample = sample();
    }

    @Test
    void readsAllFieldsExactly() throws IOException {
        assertThat(extractor.supports(xml(sample))).isTrue();
        var result = extractor.extract(xml(sample));
        assertThat(result.format()).isEqualTo(InvoiceFormat.CII);
        assertThat(result.confidence()).isEqualTo(1.0);
        assertThat(result.data()).isEqualTo(EXPECTED);
        assertThat(VatNumbers.isValidFrench(result.data().supplierVat())).isTrue();
    }

    @Test
    void takesTheVatInTheInvoiceCurrency() throws IOException {
        String twoTotals = sample.replace("<ram:TaxTotalAmount currencyID=\"EUR\">",
                "<ram:TaxTotalAmount currencyID=\"SEK\">1800.00</ram:TaxTotalAmount><ram:TaxTotalAmount currencyID=\"EUR\">");
        assertThat(extractor.extract(xml(twoTotals)).data().vat()).isEqualByComparingTo("160.00");
    }

    @Test
    void rejectsADoctype() {
        String attack = sample.replace("<rsm:CrossIndustryInvoice ",
                "<!DOCTYPE x [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]>\n<rsm:CrossIndustryInvoice ");
        assertThatThrownBy(() -> extractor.extract(xml(attack)))
                .isInstanceOf(PermanentExtractionException.class).hasMessageContaining("DOCTYPE");
    }

    @Test
    void leavesOtherDocumentsToOtherExtractors() throws IOException {
        assertThat(extractor.supports(xml("<CrossIndustryInvoice/>"))).isFalse();
        assertThat(extractor.supports(new Document("application/pdf", "", 0, () -> null))).isFalse();
    }

    private static Document xml(String content) {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        return new Document("application/xml", "0".repeat(64), bytes.length, () -> new ByteArrayInputStream(bytes));
    }
}
