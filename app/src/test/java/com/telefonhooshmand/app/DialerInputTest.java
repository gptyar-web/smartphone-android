package com.telefonhooshmand.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class DialerInputTest {
    private static final DialerInput.EmergencyDetector EMERGENCY =
            number -> "110".equals(number) || "112".equals(number) || "115".equals(number);

    @Test public void normalizesPersianArabicAndLatinDigits() {
        assertEquals("0123456789", DialerInput.normalizeDigits("۰١۲٣۴٥۶٧۸٩"));
    }

    @Test public void typingEmergencyPrefixDoesNotConsumeDigits() {
        StringBuilder number = new StringBuilder();
        for (char c : "1123456".toCharArray()) assertTrue(DialerInput.appendKey(number, String.valueOf(c)));
        assertEquals("1123456", number.toString());
        assertFalse(DialerInput.shouldDialEmergency(number.toString(), EMERGENCY));
    }

    @Test public void emergencyNumbersAreDetectedAfterNormalization() {
        assertTrue(DialerInput.shouldDialEmergency("۱۱۲", EMERGENCY));
        assertTrue(DialerInput.shouldDialEmergency("١١٠", EMERGENCY));
        assertTrue(DialerInput.shouldDialEmergency("115", EMERGENCY));
    }

    @Test public void explicitStarPrefixPreservesOverlappingCommands() {
        assertFalse(DialerInput.shouldDialEmergency("*112", EMERGENCY));
        assertEquals("112", DialerInput.commandCode("*۱۱۲", EMERGENCY));
        assertEquals("1395", DialerInput.commandCode("۱۳۹۵", EMERGENCY));
        assertEquals("86", DialerInput.commandCode("86", EMERGENCY));
        assertEquals("*123#", DialerInput.commandCode("*123#", EMERGENCY));
    }

    @Test public void handlesInternationalAndServiceCharacters() {
        StringBuilder number = new StringBuilder();
        assertTrue(DialerInput.appendKey(number, "+"));
        assertTrue(DialerInput.appendKey(number, "۴"));
        assertTrue(DialerInput.appendKey(number, "٩"));
        assertFalse(DialerInput.appendKey(number, "+"));
        assertFalse(DialerInput.appendKey(number, "a"));
        assertEquals("+49", number.toString());
        StringBuilder service = new StringBuilder();
        assertTrue(DialerInput.appendKey(service, "*"));
        assertTrue(DialerInput.appendKey(service, "۱"));
        assertTrue(DialerInput.appendKey(service, "#"));
        assertEquals("*1#", service.toString());
    }
}
