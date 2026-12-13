package com.telefonhooshmand.app;

import org.junit.Test;
import java.time.Instant;
import java.util.TimeZone;
import static org.junit.Assert.assertEquals;

public class IranClockTest {
    @Test public void nowruzAndMidnightUseTehranTime() {
        TimeZone old = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
            check("2024-03-19T20:29:00Z", "1402/12/29  23:59");
            check("2024-03-19T20:30:00Z", "1403/01/01  00:00");
            check("2025-03-20T20:29:00Z", "1403/12/30  23:59");
            check("2025-03-20T20:30:00Z", "1404/01/01  00:00");
            check("2026-03-20T20:30:00Z", "1405/01/01  00:00");
            check("2026-12-13T06:00:00Z", "1405/09/22  09:30");
            check("2026-07-01T12:00:00Z", "1405/04/10  15:30");
        } finally {
            TimeZone.setDefault(old);
        }
    }

    private static void check(String instant, String expected) {
        assertEquals(expected, IranClock.format(Instant.parse(instant).toEpochMilli()));
    }
}
