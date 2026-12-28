package com.invoiceintake.domain.model;

import java.util.Locale;

/** Canonical forms, so that "BE 0403.019.261" and "be0403019261" are the same supplier. */
public final class Normalize {
    private Normalize() {}

    /** Upper case, only letters and digits. Null when nothing is left. */
    public static String vat(String raw) {
        return clean(raw, "[^A-Z0-9]");
    }

    /** Upper case, without spaces and dots; other separators are part of the number. */
    public static String invoiceNumber(String raw) {
        return clean(raw, "[\\s\\u00A0.]");
    }

    private static String clean(String raw, String drop) {
        if (raw == null) return null;
        String value = raw.toUpperCase(Locale.ROOT).replaceAll(drop, "");
        return value.isEmpty() ? null : value;
    }
}
