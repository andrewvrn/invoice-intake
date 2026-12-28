package com.invoiceintake.extraction.xml;

import static java.time.format.DateTimeFormatter.BASIC_ISO_DATE;

import com.invoiceintake.domain.model.ExtractionResult;
import com.invoiceintake.domain.model.InvoiceData;
import com.invoiceintake.domain.model.InvoiceFormat;
import com.invoiceintake.domain.port.Document;
import com.invoiceintake.domain.port.InvoiceExtractor;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Map;
import javax.xml.namespace.QName;
import javax.xml.stream.XMLStreamException;
import org.w3c.dom.Element;

/** UN/CEFACT Cross Industry Invoice: a file of its own, or the XML inside a Factur-X / ZUGFeRD PDF. */
public class CiiExtractor implements InvoiceExtractor {
    private static final String STANDARD = "urn:un:unece:uncefact:data:standard:";
    private static final QName ROOT = new QName(STANDARD + "CrossIndustryInvoice:100", "CrossIndustryInvoice");
    private static final Map<String, String> NAMESPACES = Map.of(
            "rsm", STANDARD + "CrossIndustryInvoice:100",
            "ram", STANDARD + "ReusableAggregateBusinessInformationEntity:100",
            "udt", STANDARD + "UnqualifiedDataType:100");
    private static final String SELLER =
            "rsm:SupplyChainTradeTransaction/ram:ApplicableHeaderTradeAgreement/ram:SellerTradeParty/";
    private static final String SETTLEMENT =
            "rsm:SupplyChainTradeTransaction/ram:ApplicableHeaderTradeSettlement/";
    private static final String SUMS = SETTLEMENT + "ram:SpecifiedTradeSettlementHeaderMonetarySummation/";

    @Override
    public boolean supports(Document document) throws IOException {
        return document.mediaType().equals("application/xml") && ROOT.equals(SafeXml.rootName(document));
    }

    /** False for anything else, also for bytes that are not XML. */
    public static boolean isCii(byte[] content) {
        try {
            return ROOT.equals(SafeXml.rootName(new ByteArrayInputStream(content)));
        } catch (XMLStreamException e) {
            return false;
        }
    }

    @Override
    public ExtractionResult extract(Document document) throws IOException {
        return ExtractionResult.exact(InvoiceFormat.CII, read(SafeXml.parse(document)));
    }

    public static InvoiceData read(byte[] content) throws IOException {
        return read(SafeXml.parse(new ByteArrayInputStream(content)));
    }

    private static InvoiceData read(Element root) {
        var xml = new XmlFields(root, NAMESPACES);
        // A second TaxTotalAmount may repeat the VAT in the seller's accounting currency; that one is not ours.
        String vatPath = SUMS + "ram:TaxTotalAmount[@currencyID = ../../ram:InvoiceCurrencyCode]";
        return new InvoiceData(
                xml.text(SELLER + "ram:Name"),
                xml.text(SELLER + "ram:SpecifiedTaxRegistration/ram:ID[@schemeID = 'VA']"),
                xml.text("rsm:ExchangedDocument/ram:ID"),
                xml.date("issueDate", BASIC_ISO_DATE, "rsm:ExchangedDocument/ram:IssueDateTime/udt:DateTimeString"),
                xml.date("dueDate", BASIC_ISO_DATE,
                        SETTLEMENT + "ram:SpecifiedTradePaymentTerms/ram:DueDateDateTime/udt:DateTimeString"),
                xml.currency(SETTLEMENT + "ram:InvoiceCurrencyCode"),
                xml.amount("net", SUMS + "ram:TaxBasisTotalAmount"),
                xml.amount("vat", vatPath, SUMS + "ram:TaxTotalAmount"),
                xml.amount("total", SUMS + "ram:DuePayableAmount"));
    }
}
