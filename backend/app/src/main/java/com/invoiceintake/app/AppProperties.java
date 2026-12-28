package com.invoiceintake.app;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** @param timezone decides what "today" is when an invoice date is checked */
@Validated
@ConfigurationProperties("app")
public record AppProperties(@NotNull ZoneId timezone, @NotNull Worker worker, @NotNull Extraction extraction,
        @NotNull Security security) {

    public record Worker(
            boolean enabled,
            @Min(1) @Max(100) int batchSize,
            @NotNull Duration lease,
            @NotNull Duration shutdownTimeout,
            @NotNull Duration stuckAfter) {}

    /** @param timeout must be shorter than the lease, or another worker starts while this one is still busy */
    public record Extraction(@DecimalMin("0") @DecimalMax("1") double reviewThreshold, @NotNull Duration timeout) {}

    @AssertTrue(message = "app.extraction.timeout must be shorter than app.worker.lease")
    boolean isTimeoutWithinLease() {
        return worker == null || extraction == null || extraction.timeout().compareTo(worker.lease()) < 0;
    }

    /**
     * @param issuer    what the token must say: the address the browser uses for Keycloak
     * @param jwkSetUri where this service fetches the signing keys; inside Docker this is another address
     */
    public record Security(@NotBlank String issuer, @NotBlank String jwkSetUri, @NotBlank String audience) {}
}
