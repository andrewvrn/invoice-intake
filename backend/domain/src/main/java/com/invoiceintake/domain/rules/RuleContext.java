package com.invoiceintake.domain.rules;

import java.time.LocalDate;

/** Facts the rules need but cannot look up themselves, which keeps them pure functions. */
public record RuleContext(
        double confidence, double reviewThreshold, boolean sameNumberExists, LocalDate today) {}
