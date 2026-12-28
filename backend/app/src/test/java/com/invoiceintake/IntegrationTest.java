package com.invoiceintake;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import com.invoiceintake.application.ExtractionWorker;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.mongodb.MongoDBContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The whole application on a real database. PostgreSQL by default; a subclass with
 * {@code @ActiveProfiles("mongo")} runs the same tests on MongoDB.
 * The worker is started by hand, so nothing depends on timers.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "server.port=0",
    "management.server.port=0",
    "app.worker.enabled=false",
    "app.extraction.fake-ocr.min-delay=0s",
    "app.extraction.fake-ocr.max-delay=0s",
    "app.security.issuer=" + IntegrationTest.ISSUER
})
@AutoConfigureMockMvc
@AutoConfigureMetrics
@Import(TestDatabase.Beans.class)
abstract class IntegrationTest {
    static final String ISSUER = "http://keycloak.test/realms/invoices";
    static final RSAKey SIGNING_KEY = newKey();
    static final RequestPostProcessor CLERK = as("clerk", "finance-clerk");

    // Shared by all test classes; Testcontainers removes them when the JVM ends.
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:19.0");
    static final MongoDBContainer MONGO = new MongoDBContainer("mongo:9.0.9"); // no replica set, as in compose
    static final Path FILES;

    static {
        try {
            FILES = Files.createTempDirectory("invoice-files-");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws IOException {
        registry.add("app.storage.fs.root", FILES::toString);
        // Read only by the active profile, so a run on one database does not start the other.
        registry.add("spring.datasource.url", () -> started(POSTGRES).getJdbcUrl());
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.mongodb.uri", () -> started(MONGO).getConnectionString() + "/invoices");
        // Stands in for Keycloak's certs endpoint, so the real JwtDecoder is tested too.
        byte[] keys = new JWKSet(SIGNING_KEY).toString().getBytes(StandardCharsets.UTF_8);
        var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/certs", exchange -> {
            exchange.sendResponseHeaders(200, keys.length);
            try (var body = exchange.getResponseBody()) {
                body.write(keys);
            }
        });
        server.start();
        registry.add("app.security.jwk-set-uri", () -> "http://127.0.0.1:" + server.getAddress().getPort() + "/certs");
    }

    private static <C extends GenericContainer<?>> C started(C container) {
        container.start(); // does nothing when it runs already
        return container;
    }

    @Autowired MockMvcTester mvc;
    @Autowired ExtractionWorker worker;
    @Autowired TestDatabase db;

    String sample;

    @BeforeEach
    void cleanDatabase() throws IOException {
        db.clear();
        sample = Files.readString(Path.of(System.getProperty("samples.dir"), "peppol-ubl-invoice.xml"));
    }

    static RSAKey newKey() {
        try {
            return new RSAKeyGenerator(2048).keyID("test").generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    static RequestPostProcessor as(String name, String role) {
        return jwt().jwt(token -> token.subject(name)).authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    MvcTestResult upload(String xml) {
        return upload("invoice.xml", xml.getBytes(StandardCharsets.UTF_8));
    }

    MvcTestResult upload(String name, byte[] content) {
        return upload(CLERK, name, content);
    }

    MvcTestResult upload(RequestPostProcessor user, String name, byte[] content) {
        return mvc.post().uri("/invoices").with(user).multipart()
                .file(new MockMultipartFile("file", name, "application/octet-stream", content)).exchange();
    }

    static String id(MvcTestResult upload) throws Exception {
        return json(upload).path("id").asString();
    }

    static JsonNode json(MvcTestResult result) throws Exception {
        return JsonMapper.shared().readTree(result.getResponse().getContentAsString());
    }
}
