package com.invoiceintake.domain.rules;

import static org.assertj.core.api.Assertions.assertThat;

import com.invoiceintake.domain.model.InvoiceData;
import com.invoiceintake.domain.model.Issue;
import com.invoiceintake.domain.model.IssueCode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class InvoiceRulesTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 28);
    private static final RuleContext CLEAN = new RuleContext(1.0, 0.85, false, TODAY);

    @Test
    void aCorrectInvoiceHasNoIssues() {
        assertThat(check(invoice("BE0999999922", "1200.00", "252.00", "1452.00"), CLEAN)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"BE0999999922", "BE 0999.999.922", "0999999922", "999999922", "be0999999922"})
    void acceptsBelgianVatWithCorrectChecksum(String vat) {
        assertThat(VatNumbers.isValidBelgian(vat)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"BE 0000.000.000", "BE0999999923", "BE2999999922", "BE099999992", "BE", "FR0999999922"})
    void rejectsBelgianVatWithWrongChecksumOrShape(String vat) {
        assertThat(VatNumbers.isValidBelgian(vat)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"FR83404833048, true", "FR 83 404 833 048, true", "FR84404833048, false", "FR8340483304, false"})
    void checksFrenchVatKey(String vat, boolean valid) {
        assertThat(VatNumbers.isValidFrench(vat)).isEqualTo(valid);
    }

    @Test
    void wrongVatChecksumIsAnIssueButForeignNumbersAreNotChecked() {
        assertThat(check(invoice("BE 0000.000.000", "1200.00", "252.00", "1452.00"), CLEAN))
                .containsExactly(IssueCode.VAT_CHECKSUM);
        assertThat(check(invoice("NL000000000B00", "1200.00", "252.00", "1452.00"), CLEAN)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
        "1200.00, 252.00, 1452.00, false",
        "1200.00, 252.00, 1452.01, false", // one cent is rounding
        "1200.00, 252.00, 1452.02, true",
        "1200.00, 252.00, 1425.00, true",
        "-100.00, -21.00, -121.00, false",
    })
    void totalsMustAddUp(String net, String vat, String total, boolean mismatch) {
        var issues = check(invoice("BE0999999922", net, vat, total), CLEAN);
        assertThat(issues).isEqualTo(mismatch ? List.of(IssueCode.TOTAL_MISMATCH) : List.of());
    }

    @Test
    void reportsEveryMissingRequiredField() {
        assertThat(InvoiceRules.check(InvoiceData.EMPTY, CLEAN))
                .allMatch(issue -> issue.code() == IssueCode.MISSING_FIELD)
                .extracting(Issue::field)
                .containsExactly("supplierName", "invoiceNumber", "issueDate", "total");
    }

    @ParameterizedTest
    @CsvSource({
        "2026-12-28, 2026-12-28, ",
        "2026-12-29, 2027-01-28, issueDate",
        "2026-12-01, 2026-11-30, dueDate",
    })
    void datesMustMakeSense(LocalDate issued, LocalDate due, String badField) {
        var data = new InvoiceData("S", null, "1", issued, due, "EUR", null, null, BigDecimal.TEN);
        assertThat(InvoiceRules.check(data, CLEAN)).extracting(Issue::field)
                .isEqualTo(badField == null ? List.of() : List.of(badField));
    }

    @Test
    void duplicateAndLowConfidenceAreIssues() {
        var good = invoice("BE0999999922", "1200.00", "252.00", "1452.00");
        assertThat(check(good, new RuleContext(1.0, 0.85, true, TODAY))).containsExactly(IssueCode.DUPLICATE);
        assertThat(check(good, new RuleContext(0.84, 0.85, false, TODAY))).containsExactly(IssueCode.LOW_CONFIDENCE);
        assertThat(check(good, new RuleContext(0.85, 0.85, false, TODAY))).isEmpty();
    }

    private static List<IssueCode> check(InvoiceData data, RuleContext context) {
        return InvoiceRules.check(data, context).stream().map(Issue::code).toList();
    }

    private static InvoiceData invoice(String supplierVat, String net, String vat, String total) {
        return new InvoiceData("Peeters", supplierVat, "2026-0142", LocalDate.of(2026, 11, 16),
                LocalDate.of(2026, 12, 16), "EUR", new BigDecimal(net), new BigDecimal(vat), new BigDecimal(total));
    }
}
