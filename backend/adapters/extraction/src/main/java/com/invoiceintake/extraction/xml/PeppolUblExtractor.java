package com.invoiceintake.extraction.xml;

import static java.time.format.DateTimeFormatter.ISO_DATE;

import com.invoiceintake.domain.model.ExtractionResult;
import com.invoiceintake.domain.model.InvoiceData;
import com.invoiceintake.domain.model.InvoiceFormat;
import com.invoiceintake.domain.port.Document;
import com.invoiceintake.domain.port.InvoiceExtractor;
import com.invoiceintake.domain.port.PermanentExtractionException;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import javax.xml.namespace.QName;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/** UBL 2.1 invoices and credit notes (Peppol BIS Billing 3.0), bare or inside a Peppol SBDH envelope. */
public class PeppolUblExtractor implements InvoiceExtractor {
    private static final String UBL = "urn:oasis:names:specification:ubl:schema:xsd:";
    private static final QName ENVELOPE = new QName(
            "http://www.unece.org/cefact/namespaces/StandardBusinessDocumentHeader", "StandardBusinessDocument");
    private static final Set<QName> ROOTS =
            Set.of(new QName(UBL + "Invoice-2", "Invoice"), new QName(UBL + "CreditNote-2", "CreditNote"));
    private static final Map<String, String> NAMESPACES =
            Map.of("cac", UBL + "CommonAggregateComponents-2", "cbc", UBL + "CommonBasicComponents-2");
    private static final String PARTY = "cac:AccountingSupplierParty/cac:Party/";

    @Override
    public boolean supports(Document document) throws IOException {
        if (!document.mediaType().equals("application/xml")) return false;
        QName root = SafeXml.rootName(document);
        return ROOTS.contains(root) || ENVELOPE.equals(root);
    }

    @Override
    public ExtractionResult extract(Document document) throws IOException {
        var xml = new XmlFields(unwrap(SafeXml.parse(document)), NAMESPACES);
        String currency = xml.currency("cbc:DocumentCurrencyCode");
        // A second TaxTotal may repeat the VAT in the seller's accounting currency; that one is not ours.
        String vatPath = "cac:TaxTotal/cbc:TaxAmount[@currencyID = ../../cbc:DocumentCurrencyCode]";
        return ExtractionResult.exact(InvoiceFormat.PEPPOL_UBL, new InvoiceData(
                xml.text(PARTY + "cac:PartyLegalEntity/cbc:RegistrationName", PARTY + "cac:PartyName/cbc:Name"),
                xml.text(PARTY + "cac:PartyTaxScheme[cac:TaxScheme/cbc:ID = 'VAT']/cbc:CompanyID",
                        PARTY + "cac:PartyTaxScheme/cbc:CompanyID"),
                xml.text("cbc:ID"),
                xml.date("issueDate", ISO_DATE, "cbc:IssueDate"),
                xml.date("dueDate", ISO_DATE, "cbc:DueDate", "cac:PaymentMeans/cbc:PaymentDueDate"),
                currency,
                xml.amount("net", "cac:LegalMonetaryTotal/cbc:TaxExclusiveAmount"),
                xml.amount("vat", vatPath, "cac:TaxTotal/cbc:TaxAmount"),
                xml.amount("total", "cac:LegalMonetaryTotal/cbc:PayableAmount")));
    }

    private static Element unwrap(Element root) {
        if (isUbl(root)) return root;
        for (Node child = root.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element element && isUbl(element)) return element;
        }
        throw new PermanentExtractionException("The Peppol envelope does not contain a UBL invoice");
    }

    private static boolean isUbl(Element element) {
        return ROOTS.contains(new QName(element.getNamespaceURI(), element.getLocalName()));
    }
}
