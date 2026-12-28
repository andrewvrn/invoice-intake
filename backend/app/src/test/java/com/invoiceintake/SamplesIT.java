package com.invoiceintake;

import static org.assertj.core.api.Assertions.assertThat;

import com.invoiceintake.domain.model.Invoice;
import com.invoiceintake.domain.model.InvoiceFormat;
import com.invoiceintake.domain.model.InvoiceStatus;
import com.invoiceintake.domain.model.Issue;
import com.invoiceintake.domain.port.InvoiceRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;

/** Keeps the table of sample files in the README true. */
class SamplesIT extends IntegrationTest {
    private static final Path SAMPLES = Path.of(System.getProperty("samples.dir"));

    @Autowired InvoiceRepository invoices;

    /** The first sample is always there, so that the duplicate has something to repeat. */
    @BeforeEach
    void uploadTheFirstSample() {
        upload(sample);
        worker.processOnce();
    }

    @ParameterizedTest
    @CsvSource({
        "peppol-ubl-invoice.xml, PEPPOL_UBL, EXTRACTED,    2026-0142,    1452.00, ''",
        "cii-invoice.xml,        CII,        EXTRACTED,    FA-2026-0087,  960.00, ''",
        "factur-x-invoice.pdf,   FACTUR_X,   EXTRACTED,    FX-2026-0031,  600.00, ''",
        "text-invoice.pdf,       PDF_TEXT,   EXTRACTED,    2026-0318,     907.50, ''",
        "wrong-total.xml,        PEPPOL_UBL, NEEDS_REVIEW, 2026-0143,    1425.00, TOTAL_MISMATCH",
        "invalid-vat.xml,        PEPPOL_UBL, NEEDS_REVIEW, 2026-0144,    1452.00, VAT_CHECKSUM",
        "duplicate-number.xml,   PEPPOL_UBL, NEEDS_REVIEW, 2026-0142,    1452.00, DUPLICATE",
    })
    void aSampleGivesTheDocumentedResult(String file, InvoiceFormat format, InvoiceStatus status, String number,
            String total, String issues) throws Exception {
        var invoice = process(file);
        assertThat(invoice.format()).isEqualTo(format);
        assertThat(invoice.issues().stream().map(Issue::code).map(Enum::name).collect(Collectors.joining(",")))
                .isEqualTo(issues);
        assertThat(invoice.status()).isEqualTo(status);
        assertThat(invoice.data().invoiceNumber()).isEqualTo(number);
        assertThat(invoice.data().total()).isEqualByComparingTo(total);
        assertThat(invoice.data().supplierName()).isNotBlank();
        assertThat(invoice.data().dueDate()).isNotNull();
    }

    @Test
    void theScanGoesThroughTheFakeOcr() throws Exception {
        var invoice = process("scan-invoice.png");
        assertThat(invoice.format()).isEqualTo(InvoiceFormat.SCAN);
        assertThat(invoice.status()).isEqualTo(InvoiceStatus.EXTRACTED);
    }

    @Test
    void everySampleIsInThisTest() throws IOException {
        try (var files = Files.list(SAMPLES)) {
            assertThat(files.map(file -> file.getFileName().toString()).filter(name -> !name.startsWith("."))).hasSize(8);
        }
    }

    private Invoice process(String file) throws Exception {
        String id = id(upload(file, Files.readAllBytes(SAMPLES.resolve(file))));
        worker.processOnce();
        return invoices.findById(UUID.fromString(id)).orElseThrow();
    }
}
