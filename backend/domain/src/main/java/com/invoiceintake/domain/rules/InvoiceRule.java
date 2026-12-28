package com.invoiceintake.domain.rules;

import com.invoiceintake.domain.model.InvoiceData;
import com.invoiceintake.domain.model.Issue;
import java.util.List;

@FunctionalInterface
public interface InvoiceRule {
    List<Issue> check(InvoiceData data, RuleContext context);
}
