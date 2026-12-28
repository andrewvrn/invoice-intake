package com.invoiceintake;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.json.JsonMapper;

class ActuatorIT extends IntegrationTest {
    @LocalManagementPort int managementPort;
    @LocalServerPort int serverPort;

    /** The name of its health indicator. */
    String database() {
        return "db";
    }

    @Test
    void healthShowsOurOwnIndicatorsButNoDetails() throws Exception {
        var response = get(managementPort, "/actuator/health");
        assertThat(response.statusCode()).isEqualTo(200);
        var components = JsonMapper.shared().readTree(response.body()).path("components");
        for (String name : new String[] {database(), "storage", "queue"}) {
            assertThat(components.at("/" + name + "/status").asString()).as(name).isEqualTo("UP");
        }
        assertThat(response.body()).doesNotContain("details");
        assertThat(get(managementPort, "/actuator/health/liveness").statusCode()).isEqualTo(200);
    }

    @Test
    void aStuckQueueIsDownButTheApiStaysReady() throws Exception {
        upload(sample);
        assertThat(get(managementPort, "/actuator/health/queue").statusCode()).isEqualTo(200);

        db.setRunAfter(-600);
        assertThat(get(managementPort, "/actuator/health/queue").statusCode()).isEqualTo(503);
        assertThat(get(managementPort, "/actuator/health/readiness").statusCode()).isEqualTo(200);

        // A job in a retry pause is waiting on purpose.
        db.setRunAfter(60);
        assertThat(get(managementPort, "/actuator/health/queue").statusCode()).isEqualTo(200);
    }

    @Test
    void metricsCountTheBusinessEvents() throws Exception {
        upload(sample);
        assertThat(metrics()).containsPattern("jobs_pending\\S* 1\\.0");
        worker.processOnce();
        upload(sample.replace("PO-7781", "PO-7782")); // same number: a duplicate
        upload(sample.substring(0, 500)); // broken
        worker.processOnce();

        assertThat(metrics())
                .containsPattern("invoices_uploaded_total\\{.*type=\"application/xml\".*} ")
                .containsPattern("extraction_duration_seconds_count\\{.*format=\"PEPPOL_UBL\".*result=\"EXTRACTED\".*} ")
                .containsPattern("invoices_needs_review_total\\S* [1-9]")
                .containsPattern("jobs_dead_total\\S* [1-9]")
                .containsPattern("jobs_oldest_age_seconds\\S* 0\\.0");
    }

    @Test
    void actuatorIsNotOnThePublicPort() throws Exception {
        assertThat(get(serverPort, "/api/actuator/health").statusCode()).isEqualTo(401);
        assertThat(get(serverPort, "/actuator/health").statusCode()).isEqualTo(404);
        assertThat(get(managementPort, "/actuator/env").statusCode()).isIn(401, 404);
    }

    private String metrics() throws Exception {
        return get(managementPort, "/actuator/prometheus").body();
    }

    private static HttpResponse<String> get(int port, String path) throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
                    HttpResponse.BodyHandlers.ofString());
        }
    }
}
