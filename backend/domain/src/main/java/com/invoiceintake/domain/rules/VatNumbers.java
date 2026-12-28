package com.invoiceintake.domain.rules;

import com.invoiceintake.domain.model.Normalize;

public final class VatNumbers {
    private VatNumbers() {}

    /** Ten digits starting with 0 or 1; the last two are 97 - (first eight mod 97). */
    public static boolean isValidBelgian(String raw) {
        String d = digitsAfter("BE", raw);
        if (d == null) return false;
        if (d.length() == 9) d = "0" + d; // old notation without the leading 0
        if (!d.matches("[01][0-9]{9}")) return false;
        long base = Long.parseLong(d.substring(0, 8));
        return 97 - (base % 97) == Long.parseLong(d.substring(8));
    }

    /** Two-digit key and SIREN; key = (12 + 3 * (SIREN mod 97)) mod 97. Rare keys with letters are accepted unchecked. */
    public static boolean isValidFrench(String raw) {
        String d = digitsAfter("FR", raw);
        if (d == null || !d.matches("[A-Z0-9]{2}[0-9]{9}")) return false;
        if (!d.matches("[0-9]{11}")) return true;
        long siren = Long.parseLong(d.substring(2));
        return (12 + 3 * (siren % 97)) % 97 == Long.parseLong(d.substring(0, 2));
    }

    private static String digitsAfter(String country, String raw) {
        String vat = Normalize.vat(raw);
        if (vat == null) return null;
        return vat.startsWith(country) ? vat.substring(2) : vat;
    }
}
