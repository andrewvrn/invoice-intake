package com.invoiceintake.extraction;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TikaMediaTypeDetectorTest {
    private final TikaMediaTypeDetector detector = new TikaMediaTypeDetector();

    @TempDir
    Path dir;

    @Test
    void recognizesUblWithAndWithoutXmlDeclarationAndWithBom() throws IOException {
        String sample = Files.readString(Path.of(System.getProperty("samples.dir"), "peppol-ubl-invoice.xml"));
        assertThat(detect(sample)).isEqualTo("application/xml");
        assertThat(detect("\uFEFF" + sample)).isEqualTo("application/xml");
        assertThat(detect(sample.substring(sample.indexOf("<Invoice")))).isEqualTo("application/xml");
        Path utf16 = Files.write(dir.resolve("utf16.tmp"), 
                sample.replace("encoding=\"UTF-8\"", "encoding=\"UTF-16\"").getBytes(StandardCharsets.UTF_16));
        assertThat(detector.detect(utf16)).isEqualTo("application/xml");
    }

    @ParameterizedTest
    @CsvSource({
        "255044462d312e370a25e2e3cfd30a, application/pdf",
        "89504e470d0a1a0a0000000d49484452, image/png",
        "ffd8ffe000104a464946000101, image/jpeg",
        "49492a0008000000, image/tiff",
        "4d4d002a00000008, image/tiff",
    })
    void recognizesBinaryFormatsBySignature(String hex, String expected) throws IOException {
        Path file = Files.write(dir.resolve("wrong-extension.txt"), HexFormat.of().parseHex(hex));
        assertThat(detector.detect(file)).isEqualTo(expected);
    }

    @Test
    void theFileNameDoesNotHelpAnImpostor() throws IOException {
        Path file = Files.writeString(dir.resolve("invoice.pdf"), "<html><script>alert(1)</script></html>");
        assertThat(detector.detect(file)).isEqualTo("text/html");
        assertThat(detect("just text")).isEqualTo("text/plain");
    }

    private String detect(String content) throws IOException {
        return detector.detect(Files.write(dir.resolve("upload.tmp"), content.getBytes(StandardCharsets.UTF_8)));
    }
}
