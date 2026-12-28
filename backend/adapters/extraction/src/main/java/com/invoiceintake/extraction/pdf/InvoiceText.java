package com.invoiceintake.extraction.pdf;

import static java.util.regex.Pattern.CASE_INSENSITIVE;
import static java.util.regex.Pattern.UNICODE_CASE;

import com.invoiceintake.domain.model.ExtractionResult;
import com.invoiceintake.domain.model.InvoiceData;
import com.invoiceintake.domain.model.InvoiceFormat;
import com.invoiceintake.domain.model.Normalize;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the fields in the text of an invoice by French, Dutch and English labels. Every value gets a
 * confidence that says how it was found. A field that cannot be read stays empty: a person fills it in,
 * which is better than a wrong amount.
 */
final class InvoiceText {
    private static final double LABELLED = 0.95;
    private static final double GENERIC_LABEL = 0.90;
    private static final double RECOGNIZED = 0.85; // no label, but a typical form
    private static final double GUESS = 0.60;      // below the review threshold on purpose

    private static final Pattern INVOICE_NUMBER = label(
            "facture\\s*n\\s*[°ºo]", "n\\s*[°ºo]\\s*(?:de\\s+)?(?:la\\s+)?facture", "num[ée]ro\\s+de\\s+(?:la\\s+)?facture",
            "factuur\\s*(?:nummer|nr)", "invoice\\s*(?:number|num|no|nr|#)");
    private static final Pattern NUMBER_VALUE = Pattern.compile("(?<![\\p{L}\\d])[A-Z0-9][A-Z0-9/_.-]*", CASE_INSENSITIVE);

    private static final Pattern DUE_DATE = label(
            "date\\s+d['’]\\s?[ée]ch[ée]ance", "[ée]ch[ée]ance", "[àa]\\s+payer\\s+(?:avant|pour)(?:\\s+le)?",
            "verval(?:datum|dag)", "te\\s+betalen\\s+(?:v[oó][oó]r|op)", "due\\s+date", "payment\\s+due", "pay(?:able)?\\s+by");
    private static final Pattern ISSUE_DATE = label(
            "date\\s+de\\s+(?:la\\s+)?facture", "date\\s+d['’]\\s?[ée]mission", "date\\s+de\\s+facturation",
            "facture\\s+n\\s*[°ºo]\\s*\\S+\\s+du",
            "factuurdatum", "invoice\\s+date", "issue\\s+date", "date\\s+of\\s+issue");
    private static final Pattern ANY_DATE_LABEL = label("date", "datum");

    /**
     * Labels of the sums. The text between two labels belongs to the first one, so both
     * "one sum per line" and "all sums on one line" work. The longer label must come first.
     */
    private static final Pattern SUMS = Pattern.compile("(?<!\\p{L})(?:"
            + "(?<net>total\\s+h\\.?t\\.?(?:v\\.?a\\.?)?|montant\\s+h\\.?t\\.?|sous[- ]total|(?:total\\s+)?hors\\s+t\\.?v\\.?a\\.?"
            + "|(?:sub)?totaal\\s+excl\\.?(?:usief)?(?:\\s+btw)?|subtotaal|maatstaf(?:\\s+van\\s+heffing)?"
            + "|sub-?total|(?:total|amount)\\s+excl\\.?(?:uding)?(?:\\s+(?:vat|tax))?|net\\s+(?:amount|total)|total\\s+net)"
            + "|(?<total>total\\s+t\\.?t\\.?c\\.?|montant\\s+t\\.?t\\.?c\\.?|(?:total|montant|net)\\s+[àa]\\s+payer"
            + "|total\\s+tva\\s+(?:comprise|incluse)|totaal\\s+incl\\.?(?:usief)?(?:\\s+btw)?|(?:totaal\\s+)?te\\s+betalen(?!\\s+v[oó][oó]r)"
            + "|total\\s+incl\\.?(?:uding)?(?:\\s+(?:vat|tax))?|(?:total\\s+)?amount\\s+(?:due|payable)|total\\s+due|balance\\s+due"
            + "|grand\\s+total|invoice\\s+total)"
            + "|(?<vatTotal>(?:total|montant|totaal|bedrag)\\s+(?:de\\s+la\\s+)?(?:tva|btw|vat)|(?:tva|btw|vat)[- ]?(?:total|totaal|amount|bedrag))"
            + "|(?<vat>t\\.v\\.a\\.|tva|btw|vat)"
            + "|(?<plain>totaal|total)"
            + ")(?!\\p{L})", CASE_INSENSITIVE | UNICODE_CASE);

    /** With two decimals, so quantities, years and numbers are not amounts; and no percentages. */
    private static final Pattern AMOUNT = Pattern.compile(
            "(?<![\\d.,])-?(?:\\d{1,3}(?:([ .,'’])\\d{3})(?:\\1\\d{3}){0,2}|\\d{1,9})[.,]\\d{2}(?![\\d]|[.,]\\d|\\s*%)");

    private static final Pattern VAT_NUMBER = Pattern.compile("(?<![\\p{L}\\d])(?:"
            + "BE[ .]?[01]\\d{3}[ .]?\\d{3}[ .]?\\d{3}|FR ?\\d{2} ?\\d{3} ?\\d{3} ?\\d{3}|NL ?\\d{9} ?B ?\\d{2}|DE ?\\d{9}|LU ?\\d{8}"
            + ")(?![\\p{L}\\d])");
    private static final Pattern CUSTOMER = label("client", "factur[ée]\\s+[àa]", "destinataire", "adress[ée]\\s+[àa]",
            "klant", "gefactureerd\\s+aan", "afnemer", "customer", "bill(?:ed)?\\s+to", "invoiced?\\s+to", "buyer");
    private static final Pattern SUPPLIER = label("fournisseur", "vendeur", "[ée]metteur", "leverancier", "verkoper",
            "supplier", "seller", "vendor");
    private static final Pattern NOT_A_NAME = label("tva", "btw", "vat", "n\\s*[°ºo]", "nr", "number", "nummer", "id", "code", "ref");
    private static final Pattern COMPANY = Pattern.compile(
            "[\\p{L}\\d][\\p{L}\\d&'’., -]{1,80}?\\s(?:BVBA|BV|NV|SRL|SPRL|SARL|SAS|SA|VOF|GmbH|AG|Ltd|LLC|PLC|Inc)(?![\\p{L}\\d])");
    private static final int LINES_OF_A_BLOCK = 6;

    private static final Map<String, String> SYMBOLS = Map.of("€", "EUR", "$", "USD", "£", "GBP");
    private static final Pattern CURRENCY = Pattern.compile("(?<!\\p{L})(?:EUR|USD|GBP|CHF|SEK|DKK|NOK|PLN|CZK)(?!\\p{L})|[€$£]");

    private final List<String> lines;
    private final Map<String, Double> confidence = new HashMap<>();

    private InvoiceText(String text) {
        lines = text.lines().map(line -> line.replaceAll("[\\s\\u00A0\\u202F\\u2009]+", " ").strip())
                .filter(line -> !line.isEmpty()).toList();
    }

    static ExtractionResult read(String text) {
        return new InvoiceText(text).read();
    }

    private ExtractionResult read() {
        String number = invoiceNumber();
        LocalDate due = date("dueDate", DUE_DATE, null);
        LocalDate issued = date("issueDate", ISSUE_DATE, DUE_DATE);
        String vatNumber = supplierVat();
        String supplier = supplierName();
        String currency = currency();
        Sums sums = sums();
        var data = new InvoiceData(supplier, vatNumber, number, issued, due, currency, sums.net, sums.vat, sums.total);
        // As good as the weakest field. Missing fields are reported by the rules.
        double overall = confidence.values().stream().mapToDouble(Double::doubleValue).min().orElse(0);
        return new ExtractionResult(InvoiceFormat.PDF_TEXT, data, overall, confidence);
    }

    private String invoiceNumber() {
        return find("invoiceNumber", INVOICE_NUMBER, null, LABELLED, InvoiceText::numberIn);
    }

    /** The first word with a digit; null when that is a date, because then the columns are in another order. */
    private static String numberIn(String text) {
        for (Matcher value = NUMBER_VALUE.matcher(text); value.find(); ) {
            String word = value.group().replaceAll("[._/-]+$", "");
            if (!word.chars().anyMatch(Character::isDigit)) continue;
            return Dates.startsWithDate(text.substring(value.start())) ? null : word;
        }
        return null;
    }

    private LocalDate date(String field, Pattern label, Pattern notAfter) {
        LocalDate labelled = find(field, label, null, LABELLED, Dates::first);
        if (labelled != null || notAfter == null) return labelled;
        return find(field, ANY_DATE_LABEL, notAfter, GENERIC_LABEL, Dates::first);
    }

    /**
     * The value after the label on the same line. Otherwise on the next line, as in a table with headings;
     * the columns are lost in plain text, so that is only a guess.
     */
    private <T> T find(String field, Pattern label, Pattern excluded, double certainty, Function<String, T> parse) {
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                Matcher match = label.matcher(line);
                if (!match.find() || (excluded != null && excluded.matcher(line).find())) continue;
                String where = pass == 0 ? line.substring(match.end()) : i + 1 < lines.size() ? lines.get(i + 1) : "";
                T value = parse.apply(where);
                if (value != null) {
                    confidence.put(field, pass == 0 ? certainty : GUESS);
                    return value;
                }
            }
        }
        return null;
    }

    private record Sums(BigDecimal net, BigDecimal vat, BigDecimal total) {}

    private Sums sums() {
        BigDecimal net = null, vat = null, vatPerRate = null, total = null, plainTotal = null;
        for (String line : lines) {
            Matcher label = SUMS.matcher(line);
            boolean found = label.find();
            while (found) {
                String kind = label.group("net") != null ? "net" : label.group("total") != null ? "total"
                        : label.group("vatTotal") != null ? "vatTotal" : label.group("vat") != null ? "vat" : "plain";
                int from = label.end();
                found = label.find();
                BigDecimal amount = lastAmount(line.substring(from, found ? label.start() : line.length()));
                if (amount == null) continue;
                switch (kind) {
                    case "net" -> net = amount;
                    case "total" -> total = amount;
                    case "vatTotal" -> vat = amount;
                    case "vat" -> vatPerRate = vatPerRate == null ? amount : vatPerRate.add(amount);
                    default -> plainTotal = amount;
                }
            }
        }
        note("net", net, LABELLED);
        note("vat", vat, LABELLED);
        if (vat == null) note("vat", vat = vatPerRate, GENERIC_LABEL);
        note("total", total, LABELLED);
        if (total == null) note("total", total = plainTotal, GENERIC_LABEL);
        return new Sums(net, vat, total);
    }

    private void note(String field, Object value, double certainty) {
        if (value != null) confidence.put(field, certainty);
    }

    /** "TVA 21% sur 1.200,00 252,00": the result is the last one. */
    static BigDecimal lastAmount(String text) {
        BigDecimal last = null;
        for (Matcher match = AMOUNT.matcher(text); match.find(); ) {
            String digits = match.group().replaceAll("[^\\d-]", "");
            last = new BigDecimal(digits).movePointLeft(2); // the pattern guarantees exactly two decimals
        }
        return last;
    }

    /** An invoice shows two VAT numbers; the one in the customer's block is not ours. */
    private String supplierVat() {
        var candidates = new LinkedHashMap<String, Boolean>(); // number -> is it the customer's
        for (int i = 0; i < lines.size(); i++) {
            for (Matcher match = VAT_NUMBER.matcher(lines.get(i)); match.find(); ) {
                boolean customer = belongsToCustomer(i, match.start());
                candidates.merge(Normalize.vat(match.group()), customer, (a, b) -> a && b);
            }
        }
        if (candidates.isEmpty()) return null;
        var suppliers = candidates.entrySet().stream().filter(e -> !e.getValue()).map(Map.Entry::getKey).toList();
        confidence.put("supplierVat", suppliers.size() == 1 ? GENERIC_LABEL : GUESS);
        return suppliers.isEmpty() ? candidates.keySet().iterator().next() : suppliers.getFirst();
    }

    private String supplierName() {
        for (String line : lines) {
            Matcher label = SUPPLIER.matcher(line);
            if (!label.find()) continue;
            String name = line.substring(label.end()).replaceFirst("^[\\s:.-]+", "");
            Matcher customer = CUSTOMER.matcher(name); // two columns: "Supplier: A Customer: B"
            if (customer.find()) name = name.substring(0, customer.start()).strip();
            if (NOT_A_NAME.matcher(name).lookingAt()) continue; // "Supplier VAT: ..."
            if (name.codePoints().filter(Character::isLetter).count() > 1) {
                confidence.put("supplierName", GENERIC_LABEL);
                return name;
            }
        }
        for (int i = 0; i < lines.size(); i++) {
            for (Matcher match = COMPANY.matcher(lines.get(i)); match.find(); ) {
                if (belongsToCustomer(i, match.start())) continue;
                confidence.put("supplierName", RECOGNIZED);
                return match.group();
            }
        }
        return null;
    }

    /** The nearest heading before this place decides. */
    private boolean belongsToCustomer(int line, int position) {
        String before = lines.get(line).substring(0, position);
        for (int i = line; i >= Math.max(0, line - LINES_OF_A_BLOCK); i--) {
            String text = i == line ? before : lines.get(i);
            int customer = lastMatch(CUSTOMER, text);
            int supplier = lastMatch(SUPPLIER, text);
            if (customer >= 0 || supplier >= 0) return customer > supplier;
        }
        return false;
    }

    private static int lastMatch(Pattern pattern, String text) {
        int last = -1;
        for (Matcher match = pattern.matcher(text); match.find(); ) last = match.start();
        return last;
    }

    /** The one mentioned most; a foreign one in the small print does not win. */
    private String currency() {
        var counts = new HashMap<String, Integer>();
        var order = new ArrayList<String>();
        for (String line : lines) {
            for (Matcher match = CURRENCY.matcher(line); match.find(); ) {
                String code = SYMBOLS.getOrDefault(match.group(), match.group());
                if (counts.merge(code, 1, Integer::sum) == 1) order.add(code);
            }
        }
        String best = null;
        for (String code : order) {
            if (best == null || counts.get(code) > counts.get(best)) best = code;
        }
        note("currency", best, LABELLED);
        return best;
    }

    private static Pattern label(String... alternatives) {
        return Pattern.compile("(?<!\\p{L})(?:" + String.join("|", alternatives) + ")(?!\\p{L})", CASE_INSENSITIVE | UNICODE_CASE);
    }
}
