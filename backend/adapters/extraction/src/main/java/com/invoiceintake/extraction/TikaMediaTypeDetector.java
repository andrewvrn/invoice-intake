package com.invoiceintake.extraction;

import com.invoiceintake.domain.port.MediaTypeDetector;
import com.invoiceintake.extraction.xml.SafeXml;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.xml.stream.XMLStreamException;
import org.apache.tika.Tika;

class TikaMediaTypeDetector implements MediaTypeDetector {
    private final Tika tika = new Tika();

    @Override
    public String detect(Path file) throws IOException {
        // A stream, not the path: Tika would also look at the file name.
        try (InputStream in = Files.newInputStream(file)) {
            String type = tika.detect(in);
            return type.equals("text/plain") && isXml(file) ? "application/xml" : type;
        }
    }

    /** The XML declaration is optional, but without it (or in UTF-16) Tika sees plain text. */
    private static boolean isXml(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            SafeXml.rootName(in);
            return true;
        } catch (XMLStreamException e) {
            return false;
        }
    }
}
