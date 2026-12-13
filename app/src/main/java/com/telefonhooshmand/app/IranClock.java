package com.telefonhooshmand.app;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.Locale;
import java.util.TimeZone;

/** Tehran civil time and Solar Hijri date, independent of the device locale/time zone. */
public final class IranClock {
    private static final int[] BREAKS = {-61,9,38,199,426,686,756,818,1111,1181,1210,1635,2060,2097,2192,2262,2324,2394,2456,3178};
    private IranClock() {}

    public static String format(long epochMillis) {
        Calendar iran = new GregorianCalendar(iranZone(epochMillis), Locale.ROOT);
        iran.setTimeInMillis(epochMillis);
        int gy = iran.get(Calendar.YEAR);
        int jy = gy - 621;
        int day = iran.get(Calendar.DAY_OF_YEAR);
        int start = newYearDay(gy, jy);
        int offset = day - start;
        if (offset < 0) {
            jy--;
            offset += daysInGregorianYear(gy - 1) + start - newYearDay(gy - 1, jy);
        }
        int month = offset < 186 ? offset / 31 + 1 : (offset - 186) / 30 + 7;
        int date = offset < 186 ? offset % 31 + 1 : (offset - 186) % 30 + 1;
        return String.format(Locale.ROOT, "%04d/%02d/%02d  %02d:%02d", jy, month, date,
                iran.get(Calendar.HOUR_OF_DAY), iran.get(Calendar.MINUTE));
    }

    private static TimeZone iranZone(long epochMillis) {
        // Since 2023 Iran has used UTC+03:30 year-round. Older Android tzdata
        // may still project obsolete DST rules. Revisit if Iranian law changes.
        if (epochMillis >= 1672531200000L) return new java.util.SimpleTimeZone(12600000, "Asia/Tehran");
        return TimeZone.getTimeZone("Asia/Tehran");
    }

    private static int daysInGregorianYear(int year) {
        return year % 4 == 0 && (year % 100 != 0 || year % 400 == 0) ? 366 : 365;
    }

    // March date of Nowruz, using the Solar Hijri leap-year break sequence.
    private static int newYearDay(int gy, int jy) {
        if (jy < BREAKS[0] || jy >= BREAKS[BREAKS.length - 1]) throw new IllegalArgumentException("Solar Hijri year out of range");
        int leapJ = -14;
        int jp = BREAKS[0];
        int jump = 0;
        for (int i = 1; i < BREAKS.length; i++) {
            int jm = BREAKS[i];
            jump = jm - jp;
            if (jy < jm) break;
            leapJ += (jump / 33) * 8 + (jump % 33) / 4;
            jp = jm;
        }
        int n = jy - jp;
        leapJ += (n / 33) * 8 + ((n % 33) + 3) / 4;
        if (jump % 33 == 4 && jump - n == 4) leapJ++;
        int leapG = gy / 4 - ((gy / 100 + 1) * 3) / 4 - 150;
        int march = 20 + leapJ - leapG;
        return 31 + (daysInGregorianYear(gy) == 366 ? 29 : 28) + march;
    }
}
