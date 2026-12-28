package com.invoiceintake.domain.model;

/** Something a person has to look at. {@code field} is null when the issue is about the whole invoice. */
public record Issue(IssueCode code, String field, String message) {}
