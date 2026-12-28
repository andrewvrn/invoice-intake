package com.invoiceintake.extraction.xml;

import com.invoiceintake.domain.port.PermanentExtractionException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Iterator;
import java.util.Map;
import java.util.regex.Pattern;
import javax.xml.namespace.NamespaceContext;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;
import org.w3c.dom.Element;

/** Typed reads by XPath. A missing field is null; a present but unreadable one is an error. */
final class XmlFields {
    /** At most 12 integer digits: that is what numeric(14,2) holds. */
    private static final Pattern AMOUNT = Pattern.compile("[+-]?\\d{1,12}(\\.\\d{1,10})?");

    private final Element root;
    private final XPath xpath = XPathFactory.newDefaultInstance().newXPath();

    XmlFields(Element root, Map<String, String> namespaces) {
        this.root = root;
        this.xpath.setNamespaceContext(new Prefixes(namespaces));
    }

    /** The first path that has a value wins. */
    String text(String... paths) {
        for (String path : paths) {
            try {
                String value = xpath.evaluate(path, root).strip();
                if (!value.isEmpty()) return value;
            } catch (XPathExpressionException e) {
                throw new IllegalArgumentException("Bad XPath: " + path, e);
            }
        }
        return null;
    }

    BigDecimal amount(String name, String... paths) {
        String value = text(paths);
        if (value == null) return null;
        if (!AMOUNT.matcher(value).matches()) throw unreadable(name);
        return new BigDecimal(value).setScale(2, RoundingMode.HALF_UP);
    }

    LocalDate date(String name, DateTimeFormatter format, String... paths) {
        String value = text(paths);
        if (value == null) return null;
        try {
            return LocalDate.parse(value, format);
        } catch (DateTimeException e) {
            throw unreadable(name);
        }
    }

    String currency(String... paths) {
        String value = text(paths);
        if (value != null && !value.matches("[A-Z]{3}")) throw unreadable("currency");
        return value;
    }

    private static PermanentExtractionException unreadable(String name) {
        return new PermanentExtractionException("The field '" + name + "' has an invalid value");
    }

    private record Prefixes(Map<String, String> uris) implements NamespaceContext {
        @Override
        public String getNamespaceURI(String prefix) {
            return uris.getOrDefault(prefix, "");
        }

        @Override
        public String getPrefix(String uri) {
            return null;
        }

        @Override
        public Iterator<String> getPrefixes(String uri) {
            return Map.<String, String>of().keySet().iterator();
        }
    }
}
