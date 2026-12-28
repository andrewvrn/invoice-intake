package com.invoiceintake.extraction.xml;

import com.invoiceintake.domain.port.Document;
import com.invoiceintake.domain.port.PermanentExtractionException;
import java.io.IOException;
import java.io.InputStream;
import javax.xml.XMLConstants;
import javax.xml.namespace.QName;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import org.w3c.dom.Element;
import org.xml.sax.ErrorHandler;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

/** XML from strangers: no DOCTYPE, so no external entities (XXE) and no entity bombs. */
public final class SafeXml {
    private SafeXml() {}

    /** Reads only up to the root element. */
    static QName rootName(Document document) throws IOException {
        try (InputStream in = document.open()) {
            return rootName(in);
        } catch (XMLStreamException e) {
            throw malformed(e);
        }
    }

    /** @throws XMLStreamException when the content is not XML */
    public static QName rootName(InputStream in) throws XMLStreamException {
        var factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        var reader = factory.createXMLStreamReader(in);
        while (!reader.isStartElement()) reader.next();
        return reader.getName();
    }

    static Element parse(Document document) throws IOException {
        try (InputStream in = document.open()) {
            return parse(in);
        }
    }

    static Element parse(InputStream in) throws IOException {
        try {
            var factory = DocumentBuilderFactory.newDefaultNSInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            var builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new Throwing());
            return builder.parse(in).getDocumentElement();
        } catch (SAXException e) {
            throw malformed(e);
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static PermanentExtractionException malformed(Exception cause) {
        // The parser's message can quote the document, so it stays in the cause.
        return new PermanentExtractionException("The XML is malformed or uses a forbidden DOCTYPE", cause);
    }

    /** The default handler prints to stderr. */
    private static class Throwing implements ErrorHandler {
        @Override
        public void warning(SAXParseException e) {}

        @Override
        public void error(SAXParseException e) throws SAXException {
            throw e;
        }

        @Override
        public void fatalError(SAXParseException e) throws SAXException {
            throw e;
        }
    }
}
