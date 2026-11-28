package org.donornexa.backend.validation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InputPatternsTest {

    @Test
    void normalizesAndFormatsValidCnicInBothFormats() {
        assertEquals("3520212345671", InputPatterns.normalizeCnic("35202-1234567-1"));
        assertEquals("3520212345671", InputPatterns.normalizeCnic("3520212345671"));
        assertEquals("3520212345671", InputPatterns.normalizeCnic(" 35202-1234567-1 "));
        assertEquals("35202-1234567-1", InputPatterns.formatCnic("3520212345671"));
        assertNull(InputPatterns.normalizeCnic(null));
        assertNull(InputPatterns.formatCnic(null));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "   ",
            "35202-1234x567-1",
            "352021234567a",
            "35202-123456-1",
            "35202123456712",
            "3520-21234567-1",
            "35202-12345671",
            "35202 1234567 1"
    })
    void rejectsMalformedCnicWithoutEchoingRawValue(String invalid) {
        assertFalse(InputPatterns.isValidCnicInput(invalid));
        var error = assertThrows(IllegalArgumentException.class, () -> InputPatterns.normalizeCnic(invalid));
        assertTrue(error.getMessage().contains("#####-#######-#"));
        if (!invalid.isBlank()) {
            assertFalse(error.getMessage().contains(invalid.trim()));
        }
    }

    @Test
    void normalizesAndFormatsValidMobileInBothFormats() {
        assertEquals("03001234567", InputPatterns.normalizeMobile("03001234567"));
        assertEquals("03001234567", InputPatterns.normalizeMobile("0300-1234567"));
        assertEquals("03001234567", InputPatterns.normalizeMobile(" 0300-1234567 "));
        assertEquals("0300-1234567", InputPatterns.formatMobile("03001234567"));
        assertNull(InputPatterns.normalizeMobile(null));
        assertNull(InputPatterns.formatMobile(null));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "   ",
            "04001234567",
            "0300123456",
            "030012345678",
            "0300123456a",
            "030-01234567",
            "0300-1234x67",
            "+923001234567"
    })
    void rejectsMalformedMobileWithoutEchoingRawValue(String invalid) {
        assertFalse(InputPatterns.isValidMobileInput(invalid));
        var error = assertThrows(IllegalArgumentException.class, () -> InputPatterns.normalizeMobile(invalid));
        assertTrue(error.getMessage().contains("03XX-XXXXXXX"));
        if (!invalid.isBlank()) {
            assertFalse(error.getMessage().contains(invalid.trim()));
        }
    }

    @Test
    void validatesAndNormalizesEmailCaseConsistently() {
        assertTrue(InputPatterns.isValidEmailInput("  Donor.Ali@Example.COM "));
        assertEquals("donor.ali@example.com", InputPatterns.normalizeEmail("  Donor.Ali@Example.COM "));
        assertFalse(InputPatterns.isValidEmailInput("not-an-email"));
        assertFalse(InputPatterns.isValidEmailInput("user@localhost"));
        assertFalse(InputPatterns.isValidEmailInput("user@bad..com"));
    }
}
