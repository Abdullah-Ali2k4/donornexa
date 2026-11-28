package org.donornexa.backend.service;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CsvExporterTest {
    private final CsvExporter exporter = new CsvExporter();

    @Test
    void neutralizesFormulaPrefixesBeforeQuoting() {
        assertEquals("'=cmd|' /C calc'!A0", exporter.escapeCell("=cmd|' /C calc'!A0"));
        assertEquals("'+1+1", exporter.escapeCell("+1+1"));
        assertEquals("'-2+3", exporter.escapeCell("-2+3"));
        assertEquals("'@SUM(1+1)", exporter.escapeCell("@SUM(1+1)"));
        assertEquals("'\tcmd", exporter.escapeCell("\tcmd"));
        assertEquals("\"'=SUM(\"\"A1\"\")\"", exporter.escapeCell("=SUM(\"A1\")"));
        assertEquals("\"'\rline\"", exporter.escapeCell("\rline"));
        assertEquals("\"'\nline\"", exporter.escapeCell("\nline"));
    }

    @Test
    void escapesCommasQuotesNewlinesAndNullsPerRfc4180() {
        assertEquals("", exporter.escapeCell(null));
        assertEquals("\"Lahore, PK\"", exporter.escapeCell("Lahore, PK"));
        assertEquals("\"He said \"\"hi\"\"\"", exporter.escapeCell("He said \"hi\""));

        byte[] csv = exporter.writeCsv(
                List.of("name", "note"),
                List.of(List.of("=cmd", "normal, value")));
        assertEquals("name,note\r\n'=cmd,\"normal, value\"\r\n", new String(csv, StandardCharsets.UTF_8));
    }
}
