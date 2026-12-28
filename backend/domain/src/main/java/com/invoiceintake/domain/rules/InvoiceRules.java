package com.invoiceintake.domain.rules;

import com.invoiceintake.domain.model.InvoiceData;
import com.invoiceintake.domain.model.Issue;
import com.invoiceintake.domain.model.IssueCode;
import com.invoiceintake.domain.model.Normalize;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** Business checks after extraction. Every issue found sends the invoice to a person. */
public final class InvoiceRules {
    private static final BigDecimal TOLERANCE = new BigDecimal("0.01");

    private static final List<InvoiceRule> ALL = List.of(
            InvoiceRules::requiredFields,
            InvoiceRules::totalsAddUp,
            InvoiceRules::vatNumber,
            InvoiceRules::dates,
            InvoiceRules::duplicate,
            InvoiceRules::confidence);

    private InvoiceRules() {}

    public static List<Issue> check(InvoiceData data, RuleContext context) {
        return ALL.stream().flatMap(rule -> rule.check(data, context).stream()).toList();
    }

    static List<Issue> requiredFields(InvoiceData data, RuleContext context) {
        var issues = new ArrayList<Issue>();
        require(issues, "supplierName", data.supplierName());
        require(issues, "invoiceNumber", data.invoiceNumber());
        require(issues, "issueDate", data.issueDate());
        require(issues, "total", data.total());
        return issues;
    }

    private static void require(List<Issue> issues, String field, Object value) {
        if (value == null || value.toString().isBlank()) {
            issues.add(new Issue(IssueCode.MISSING_FIELD, field, "Required field is missing"));
        }
    }

    static List<Issue> totalsAddUp(InvoiceData data, RuleContext context) {
        if (data.net() == null || data.vat() == null || data.total() == null) return List.of();
        BigDecimal difference = data.net().add(data.vat()).subtract(data.total()).abs();
        return issueIf(difference.compareTo(TOLERANCE) > 0,
                IssueCode.TOTAL_MISMATCH, "total", "Net amount plus VAT does not equal the total");
    }

    static List<Issue> vatNumber(InvoiceData data, RuleContext context) {
        String vat = Normalize.vat(data.supplierVat());
        if (vat == null) return List.of();
        boolean invalid = (vat.startsWith("BE") && !VatNumbers.isValidBelgian(vat))
                || (vat.startsWith("FR") && !VatNumbers.isValidFrench(vat));
        return issueIf(invalid, IssueCode.VAT_CHECKSUM, "supplierVat", "The VAT number does not pass its checksum");
    }

    static List<Issue> dates(InvoiceData data, RuleContext context) {
        if (data.issueDate() == null) return List.of();
        var issues = new ArrayList<Issue>();
        if (data.issueDate().isAfter(context.today())) {
            issues.add(new Issue(IssueCode.DATE_INCONSISTENT, "issueDate", "The invoice date is in the future"));
        }
        if (data.dueDate() != null && data.dueDate().isBefore(data.issueDate())) {
            issues.add(new Issue(IssueCode.DATE_INCONSISTENT, "dueDate", "The due date is before the invoice date"));
        }
        return issues;
    }

    static List<Issue> duplicate(InvoiceData data, RuleContext context) {
        return issueIf(context.sameNumberExists(), IssueCode.DUPLICATE, "invoiceNumber",
                "Another invoice from this supplier has the same number");
    }

    static List<Issue> confidence(InvoiceData data, RuleContext context) {
        return issueIf(context.confidence() < context.reviewThreshold(), IssueCode.LOW_CONFIDENCE, null,
                "The extraction confidence is below the review threshold");
    }

    private static List<Issue> issueIf(boolean found, IssueCode code, String field, String message) {
        return found ? List.of(new Issue(code, field, message)) : List.of();
    }
}
