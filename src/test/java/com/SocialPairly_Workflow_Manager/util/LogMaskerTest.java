package com.SocialPairly_Workflow_Manager.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LogMaskerTest {

    @Test
    void masksEmailLocalPart() {
        assertEquals("j***@example.com", LogMasker.email("john.doe@example.com"));
        assertEquals("***", LogMasker.email("@example.com"));
        assertEquals("***", LogMasker.email("not-an-email"));
        assertEquals("***", LogMasker.email(null));
        assertEquals("***", LogMasker.email("   "));
        assertEquals("***", LogMasker.email("trailing@"));
        assertEquals("a***@b.co", LogMasker.email(" a@b.co "));
    }

    @Test
    void keepsOnlyLastFourPhoneDigits() {
        assertEquals("***3210", LogMasker.phone("+91-9876543210"));
        assertEquals("***", LogMasker.phone("12"));
        assertEquals("***", LogMasker.phone(" "));
        assertEquals("***", LogMasker.phone(null));
        assertEquals("***", LogMasker.phone("abc"));
        assertEquals("***9999", LogMasker.phone("(555) 123-9999"));
    }

    @Test
    void picksFormatFromIdentifierShape() {
        assertEquals("a***@socialpairly.com", LogMasker.identifier("admin@socialpairly.com"));
        assertEquals("***3210", LogMasker.identifier("+919876543210"));
        assertEquals("***", LogMasker.identifier(null));
        assertEquals("***", LogMasker.identifier("   "));
        assertEquals("***", LogMasker.identifier(""));
    }
}
