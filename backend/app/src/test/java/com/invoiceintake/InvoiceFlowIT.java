package com.invoiceintake;

import static org.assertj.core.api.Assertions.assertThat;

import com.invoiceintake.domain.port.JobQueue;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashSet;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

/** The whole path from upload to search. */
class InvoiceFlowIT extends IntegrationTest {
    @Autowired JobQueue jobs;

    @Test
    void uploadIsProcessedAndFound() throws Exception {
        var upload = upload(sample);
        assertThat(upload).hasStatus(202);
        assertThat(json(upload).path("status").asString()).isEqualTo("RECEIVED");
        String id = id(upload);
        assertThat(upload).headers().hasValue("Location", "/invoices/" + id);

        assertThat(worker.processOnce()).isEqualTo(1);

        JsonNode invoice = get(id);
        assertThat(invoice.path("status").asString()).isEqualTo("EXTRACTED");
        assertThat(invoice.path("format").asString()).isEqualTo("PEPPOL_UBL");
        assertThat(invoice.path("issues")).isEmpty();
        assertThat(invoice.at("/data/supplierVat").asString()).isEqualTo("BE0999999922");
        assertThat(invoice.at("/data/total/amount").asString()).isEqualTo("1452.00");
        assertThat(invoice.at("/data/total/currency").asString()).isEqualTo("EUR");
        assertThat(db.auditActions()).containsExactly("UPLOADED", "EXTRACTED", "VIEWED");
        assertThat(invoice.at("/source/uploadedBy").asString()).isEqualTo("clerk");

        for (String hit : new String[] {"supplier=peeters", "supplier=BE 0999.999.922", "number=2026-0142",
                "from=2026-11-16&to=2026-11-16", "status=EXTRACTED&sort=ISSUE_DATE_ASC"}) {
            JsonNode page = search(hit);
            assertThat(page.path("totalItems").asInt()).as(hit).isEqualTo(1);
            assertThat(page.at("/items/0/id").asString()).as(hit).isEqualTo(id);
        }
        for (String miss : new String[] {"supplier=jansen", "supplier=%25", "supplier=pe_ters", "number=2026",
                "from=2026-11-17", "status=FAILED", "page=1"}) {
            assertThat(search(miss).path("items")).as(miss).isEmpty();
        }
    }

    @Test
    void sameFileReturnsTheSameInvoice() throws Exception {
        String id = id(upload(sample));
        worker.processOnce();

        var again = upload(sample);
        assertThat(again).hasStatus(200);
        assertThat(id(again)).isEqualTo(id);
        assertThat(json(again).path("status").asString()).isEqualTo("EXTRACTED");
        assertThat(worker.processOnce()).isZero();
    }

    @Test
    void parallelUploadsOfOneFileCreateOneInvoice() throws Exception {
        var ids = new HashSet<String>();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            Callable<String> task = () -> id(upload(sample));
            var futures = java.util.stream.IntStream.range(0, 8).mapToObj(i -> pool.submit(task)).toList();
            for (var future : futures) ids.add(future.get());
        }
        assertThat(ids).hasSize(1);
        assertThat(db.jobStates()).hasSize(1);
    }

    @Test
    void suspiciousInvoicesGoToReview() throws Exception {
        String original = id(upload(sample));
        worker.processOnce();
        String duplicate = id(upload(sample.replace("PO-7781", "PO-7782")));
        String wrongTotal = id(upload(sample.replace("2026-0142", "2026-0143")
                .replace(">1452.00</cbc:PayableAmount>", ">1425.00</cbc:PayableAmount>")));
        String badVat = id(upload(sample.replace("2026-0142", "2026-0144").replace("BE0999999922", "BE 0000.000.000")));
        worker.processOnce();

        assertThat(get(original).path("status").asString()).isEqualTo("EXTRACTED");
        assertReview(duplicate, "DUPLICATE");
        assertReview(wrongTotal, "TOTAL_MISMATCH");
        assertReview(badVat, "VAT_CHECKSUM");
    }

    @Test
    void brokenDocumentFailsAtOnceWithAReason() throws Exception {
        String id = id(upload(sample.substring(0, sample.length() / 2)));
        worker.processOnce();

        JsonNode invoice = get(id);
        assertThat(invoice.path("status").asString()).isEqualTo("FAILED");
        assertThat(invoice.path("failureReason").asString()).contains("malformed");
        assertThat(db.jobStates()).containsExactly("DEAD");
    }

    @Test
    void aTemporaryErrorIsRetriedAndThenGivenUp() throws Exception {
        String id = id(upload(sample));
        Path stored = FILES.resolve(db.storageKey());
        Path hidden = Files.move(stored, FILES.resolve("hidden"));
        try {
            worker.processOnce();
            assertThat(get(id).path("status").asString()).isEqualTo("PROCESSING");
            assertThat(worker.processOnce()).as("waits for the backoff").isZero();

            db.setRunAfter(0);
            db.setAttempts(4);
            worker.processOnce();
            assertThat(get(id).path("status").asString()).isEqualTo("FAILED");
        } finally {
            Files.move(hidden, stored);
        }
    }

    @Test
    void aCrashedWorkersJobIsTakenOver() throws Exception {
        String id = id(upload(sample));
        assertThat(jobs.claim(1, "crashed", Duration.ofMinutes(2))).hasSize(1);
        db.expireLeases();
        assertThat(worker.processOnce()).isZero();
        worker.reclaimExpired();
        assertThat(worker.processOnce()).isEqualTo(1);
        assertThat(get(id).path("status").asString()).isEqualTo("EXTRACTED");
    }

    @Test
    void aCrossIndustryInvoiceIsProcessed() throws Exception {
        String cii = Files.readString(Path.of(System.getProperty("samples.dir"), "cii-invoice.xml"));
        String id = id(upload(cii));
        worker.processOnce();
        JsonNode invoice = get(id);
        assertThat(invoice.path("format").asString()).isEqualTo("CII");
        assertThat(invoice.path("status").asString()).isEqualTo("EXTRACTED");
        assertThat(invoice.at("/data/total/amount").asString()).isEqualTo("960.00");
    }

    @Test
    void aScanGoesThroughTheFakeOcr() throws Exception {
        byte[] png = java.util.HexFormat.of().parseHex("89504e470d0a1a0a0000000d49484452");
        String id = id(upload("scan.png", png));
        worker.processOnce();
        JsonNode invoice = get(id);
        assertThat(invoice.path("format").asString()).isEqualTo("SCAN");
        assertThat(invoice.path("status").asString()).isIn("EXTRACTED", "NEEDS_REVIEW");
    }

    @Test
    void downloadReturnsTheOriginalAsAnAttachment() throws Exception {
        String id = id(upload("../../факту́ра \"1\".xml", sample.getBytes(StandardCharsets.UTF_8)));
        var download = mvc.get().with(CLERK).uri("/invoices/{id}/file", id).exchange();
        assertThat(download).hasStatusOk().bodyText().isEqualTo(sample);
        assertThat(download).headers().hasValue("X-Content-Type-Options", "nosniff");
        assertThat(download.getResponse().getHeader("Content-Disposition")).startsWith("attachment;").doesNotContain("..");
        assertThat(db.auditActions()).containsExactly("UPLOADED", "DOWNLOADED");
    }

    @Test
    void errorsAreProblemDetails() throws Exception {
        assertProblem(mvc.get().with(CLERK).uri("/invoices/{id}", UUID.randomUUID()).exchange(), 404);
        assertProblem(mvc.get().with(CLERK).uri("/invoices/{id}/file", UUID.randomUUID()).exchange(), 404);
        assertProblem(mvc.get().with(CLERK).uri("/invoices/not-a-uuid").exchange(), 400);
        assertProblem(mvc.get().with(CLERK).uri("/invoices?size=1000").exchange(), 400);
        assertProblem(mvc.get().with(CLERK).uri("/invoices?from=2026-12-01&to=2026-11-01").exchange(), 400);
        assertProblem(mvc.get().with(CLERK).uri("/invoices?status=NOPE").exchange(), 400);
        assertProblem(upload("empty.xml", new byte[0]), 400);
        assertProblem(upload("invoice.pdf", "<html><script>alert(1)</script></html>".getBytes()), 415);
        assertProblem(mvc.post().with(CLERK).uri("/invoices").multipart().exchange(), 400);
    }

    @Test
    void swaggerUiShowsTheContractAndNothingGenerated() throws Exception {
        assertThat(mvc.get().uri("/swagger-ui.html").exchange()).hasStatus3xxRedirection();
        assertThat(mvc.get().uri("/swagger-ui/index.html").exchange()).hasStatusOk();
        var config = mvc.get().uri("/v3/api-docs/swagger-config").exchange();
        assertThat(json(config).path("url").asString()).isEqualTo("/api/openapi.yaml");
        assertThat(mvc.get().uri("/openapi.yaml").exchange()).hasStatusOk().bodyText().startsWith("openapi: 3.1.0");
        assertThat(mvc.get().with(CLERK).uri("/v3/api-docs").exchange()).hasStatus(404);
    }

    private void assertReview(String id, String code) throws Exception {
        JsonNode invoice = get(id);
        assertThat(invoice.path("status").asString()).as(code).isEqualTo("NEEDS_REVIEW");
        assertThat(invoice.path("issues")).as(code).hasSize(1);
        assertThat(invoice.at("/issues/0/code").asString()).isEqualTo(code);
    }

    private static void assertProblem(MvcTestResult result, int status) {
        assertThat(result).hasStatus(status).hasContentType("application/problem+json");
    }

    private JsonNode get(String id) throws Exception {
        var result = mvc.get().with(CLERK).uri("/invoices/{id}", id).exchange();
        assertThat(result).hasStatusOk();
        return json(result);
    }

    private JsonNode search(String query) throws Exception {
        var result = mvc.get().with(CLERK).uri(java.net.URI.create("/invoices?" + query.replace(" ", "%20"))).exchange();
        assertThat(result).hasStatusOk();
        return json(result);
    }
}
