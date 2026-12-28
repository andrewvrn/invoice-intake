package com.invoiceintake.domain.port;

import java.util.List;

public record Page<T>(List<T> items, int page, int size, long totalItems) {
    public int totalPages() {
        return Math.toIntExact((totalItems + size - 1) / size);
    }
}
