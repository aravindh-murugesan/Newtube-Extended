package com.newtube.mobile.ui.playback;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Calendar;
import java.util.TimeZone;

public class EndingTimeFormatterTest {

    @Test
    public void remainingWallMs_scalesByPlaybackSpeedAndGuardsInvalid() {
        assertEquals(60_000L, EndingTimeFormatter.remainingWallMs(60_000L, 120_000L, 1f));
        assertEquals(30_000L, EndingTimeFormatter.remainingWallMs(60_000L, 120_000L, 2f));
        assertEquals(120_000L, EndingTimeFormatter.remainingWallMs(60_000L, 120_000L, 0.5f));
        assertEquals(-1L, EndingTimeFormatter.remainingWallMs(120_000L, 120_000L, 1f));
        assertEquals(-1L, EndingTimeFormatter.remainingWallMs(10_000L, 0L, 1f));
        assertEquals(-1L, EndingTimeFormatter.remainingWallMs(10_000L, 120_000L, 0f));
    }

    @Test
    public void formatEndingTime_formats12And24HourWithSpeed() {
        TimeZone utc = TimeZone.getTimeZone("UTC");
        Calendar cal = Calendar.getInstance(utc);
        cal.set(2026, Calendar.DECEMBER, 22, 13, 0, 0);
        cal.set(Calendar.MILLISECOND, 0);
        long nowMs = cal.getTimeInMillis();

        // 1 hour remaining at 1x -> 14:00 / 2:00 PM
        assertEquals("14:00", EndingTimeFormatter.formatEndingTime(nowMs, 0L, 3_600_000L, 1f, true, utc));
        assertEquals("2:00 PM", EndingTimeFormatter.formatEndingTime(nowMs, 0L, 3_600_000L, 1f, false, utc));

        // 1 hour remaining at 2x -> 13:30
        assertEquals("13:30", EndingTimeFormatter.formatEndingTime(nowMs, 0L, 3_600_000L, 2f, true, utc));

        // Under 10s left or live/unknown -> hidden
        assertEquals("", EndingTimeFormatter.formatEndingTime(nowMs, 55_000L, 60_000L, 1f, true, utc));
        assertEquals("", EndingTimeFormatter.formatEndingTime(nowMs, 0L, 0L, 1f, true, utc));
    }

    @Test
    public void formatRemaining_handlesMinutesHoursAndZero() {
        assertEquals("-8:12", EndingTimeFormatter.formatRemaining(108_000L, 600_000L));
        assertEquals("-1:04:20", EndingTimeFormatter.formatRemaining(0L, 3_860_000L));
        assertEquals("", EndingTimeFormatter.formatRemaining(60_000L, 60_000L));
        assertEquals("", EndingTimeFormatter.formatRemaining(0L, 0L));
    }

    @Test
    public void formatEndingTime_cacheRespectsFormatTimezoneAndLocaleSwitches() {
        TimeZone utc = TimeZone.getTimeZone("UTC");
        TimeZone ist = TimeZone.getTimeZone("Asia/Kolkata");
        Calendar cal = Calendar.getInstance(utc);
        cal.set(2026, Calendar.DECEMBER, 22, 13, 0, 0);
        cal.set(Calendar.MILLISECOND, 0);
        long nowMs = cal.getTimeInMillis();

        java.util.Locale prev = java.util.Locale.getDefault();
        try {
            java.util.Locale.setDefault(java.util.Locale.US);
            assertEquals("14:00", EndingTimeFormatter.formatEndingTime(nowMs, 0L, 3_600_000L, 1f, true, utc));
            assertEquals("2:00 PM", EndingTimeFormatter.formatEndingTime(nowMs, 0L, 3_600_000L, 1f, false, utc));
            assertEquals("19:30", EndingTimeFormatter.formatEndingTime(nowMs, 0L, 3_600_000L, 1f, true, ist));
            // Switch locale and verify cache doesn't return stale formatter
            java.util.Locale.setDefault(java.util.Locale.UK);
            assertEquals("14:00", EndingTimeFormatter.formatEndingTime(nowMs, 0L, 3_600_000L, 1f, true, utc));
            assertEquals("19:30", EndingTimeFormatter.formatEndingTime(nowMs, 0L, 3_600_000L, 1f, true, ist));
        } finally {
            java.util.Locale.setDefault(prev);
        }
    }
}
