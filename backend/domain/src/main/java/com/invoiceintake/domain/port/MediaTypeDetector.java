package com.invoiceintake.domain.port;

import java.io.IOException;
import java.nio.file.Path;

/** Detects the type from the bytes, never from the file name or the client's header. */
public interface MediaTypeDetector {
    String detect(Path file) throws IOException;
}
