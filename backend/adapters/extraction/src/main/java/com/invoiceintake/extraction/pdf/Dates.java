package com.invoiceintake.extraction.pdf;

import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Dates as invoices print them. 03/04/2026 is 3 April: the day comes first in Belgium and France. */
final class Dates {
    private static final Pattern DATE = Pattern.compile("(?<!\\d)(?:"
            + "(?<y>\\d{4})-(?<m>\\d{1,2})-(?<d>\\d{1,2})"
            + "|(?<d2>\\d{1,2})[/.-](?<m2>\\d{1,2})[/.-](?<y2>\\d{4}|\\d{2})"
            + "|(?<d3>\\d{1,2})(?:er|st|nd|rd|th)?\\s+(?<n3>\\p{L}{3,9})\\.?\\s+(?<y3>\\d{4})"
            + ")(?!\\d)|(?<!\\p{L})(?<n4>\\p{L}{3,9})\\.?\\s+(?<d4>\\d{1,2})(?:st|nd|rd|th)?,?\\s+(?<y4>\\d{4})(?!\\d)");

    /** French, Dutch and English beginnings, without accents, that belong to one month only. */
    private static final List<List<String>> MONTHS = List.of(
            List.of("jan"), List.of("feb", "fev"), List.of("mar", "maa", "mrt"), List.of("apr", "avr"),
            List.of("may", "mai", "mei"), List.of("jun", "juin"), List.of("jul", "juil"), List.of("aug", "aou"),
            List.of("sep"), List.of("oct", "okt"), List.of("nov"), List.of("dec"));

    private Dates() {}

    /** Null when there is no date, or one that does not exist. */
    static LocalDate first(String text) {
        for (Matcher match = DATE.matcher(text); match.find(); ) {
            LocalDate date = date(match);
            if (date != null) return date;
        }
        return null;
    }

    static boolean startsWithDate(String text) {
        Matcher match = DATE.matcher(text);
        return match.lookingAt() && date(match) != null;
    }

    private static LocalDate date(Matcher match) {
        try {
            if (match.group("y") != null) return of(match.group("y"), number(match.group("m")), match.group("d"));
            if (match.group("y2") != null) return of(match.group("y2"), number(match.group("m2")), match.group("d2"));
            if (match.group("y3") != null) return of(match.group("y3"), month(match.group("n3")), match.group("d3"));
            return of(match.group("y4"), month(match.group("n4")), match.group("d4"));
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static LocalDate of(String year, int month, String day) {
        int y = number(year);
        return LocalDate.of(year.length() == 2 ? 2000 + y : y, month, number(day));
    }

    private static int number(String digits) {
        return Integer.parseInt(digits);
    }

    private static int month(String name) {
        String plain = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
        for (int i = 0; i < MONTHS.size(); i++) {
            if (MONTHS.get(i).stream().anyMatch(plain::startsWith)) return i + 1;
        }
        throw new DateTimeException("not a month");
    }
}
