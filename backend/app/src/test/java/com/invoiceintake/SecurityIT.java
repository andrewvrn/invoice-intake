package com.invoiceintake;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

class SecurityIT extends IntegrationTest {

    @Test
    void everythingNeedsAToken() {
        String anId = UUID.randomUUID().toString();
        for (String path : List.of("/invoices", "/invoices/" + anId, "/invoices/" + anId + "/file", "/anything")) {
            var result = mvc.get().uri(path).exchange();
            assertThat(result).as(path).hasStatus(401).hasContentType("application/problem+json");
            assertThat(result.getResponse().getHeader("WWW-Authenticate")).startsWith("Bearer");
        }
        assertThat(mvc.post().uri("/invoices").exchange()).hasStatus(401);
    }

    @Test
    void rolesDecideWhoMayUpload() {
        byte[] file = sample.getBytes();
        var auditor = upload(as("auditor", "auditor"), "a.xml", file);
        assertThat(auditor).hasStatus(403).hasContentType("application/problem+json");
        assertThat(upload(as("guest", "something-else"), "a.xml", file)).hasStatus(403);
        assertThat(upload(as("reviewer", "finance-reviewer"), "a.xml", file)).hasStatus(202);
    }

    @Test
    void rolesDecideWhoMayRead() {
        for (String role : List.of("finance-clerk", "finance-reviewer", "auditor")) {
            assertThat(mvc.get().uri("/invoices").with(as("someone", role))).as(role).hasStatusOk();
        }
        assertThat(mvc.get().uri("/invoices").with(as("guest", "something-else"))).hasStatus(403);
    }

    @Test
    void acceptsATokenLikeKeycloakIssuesIt() throws Exception {
        assertThat(search(token(SIGNING_KEY, claims -> {}))).hasStatusOk();
    }

    @Test
    void rejectsTokensThatAreNotForUs() throws Exception {
        var past = Date.from(Instant.now().minusSeconds(600));
        assertThat(search(token(SIGNING_KEY, c -> c.expirationTime(past)))).as("expired").hasStatus(401);
        assertThat(search(token(SIGNING_KEY, c -> c.issuer("http://evil.test/realms/invoices")))).as("issuer").hasStatus(401);
        assertThat(search(token(SIGNING_KEY, c -> c.audience("account")))).as("audience").hasStatus(401);
        assertThat(search(token(SIGNING_KEY, c -> c.audience((String) null)))).as("no audience").hasStatus(401);
        assertThat(search(token(newKey(), c -> {}))).as("signature").hasStatus(401);
        assertThat(search("not-a-token")).as("garbage").hasStatus(401);
        assertThat(search(token(SIGNING_KEY, c -> c.claim("realm_access", null)))).as("no roles").hasStatus(403);
    }

    private MvcTestResult search(String token) {
        return mvc.get().uri("/invoices").header("Authorization", "Bearer " + token).exchange();
    }

    private static String token(RSAKey key, Consumer<JWTClaimsSet.Builder> change) throws Exception {
        var claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(List.of("invoice-api", "account"))
                .subject(UUID.randomUUID().toString())
                .claim("preferred_username", "clerk")
                .claim("realm_access", Map.of("roles", List.of("finance-clerk", "offline_access")))
                .issueTime(new Date())
                .expirationTime(Date.from(Instant.now().plusSeconds(300)));
        change.accept(claims);
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build(), claims.build());
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }
}
