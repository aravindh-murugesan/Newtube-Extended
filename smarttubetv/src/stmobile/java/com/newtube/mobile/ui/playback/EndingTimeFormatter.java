package com.newtube.mobile.ui.playback;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * NEWTUBE-EXTENDED: pure formatter for the player's wall-clock "ends at" timestamp and scrub
 * remaining-time readout, scaled by the active playback speed.
 */
public final class EndingTimeFormatter {
    private static final long MIN_REMAINING_TO_SHOW_MS = 10_000L;

    private static final class CachedFormatter {
        boolean is24Hour;
        String localeTag;
        String tzId;
        SimpleDateFormat sdf;
        final Date scratchDate = new Date();
    }

    private static final ThreadLocal<CachedFormatter> FORMATTER_CACHE =
            new ThreadLocal<CachedFormatter>() {
                @Override
                protected CachedFormatter initialValue() {
                    return new CachedFormatter();
                }
            };

    private EndingTimeFormatter() {
    }

    /** Remaining wall-clock milliseconds taking playback speed into account, or -1 if invalid. */
    public static long remainingWallMs(long positionMs, long durationMs, float speed) {
        if (durationMs <= 0L || speed <= 0f) {
            return -1L;
        }
        long clampedPos = Math.max(0L, positionMs);
        long remainingContent = durationMs - clampedPos;
        if (remainingContent <= 0L) {
            return -1L;
        }
        return Math.round(remainingContent / speed);
    }

    /** Formats the clock time when playback will finish (e.g. "14:32" or "2:32 PM"), or "". */
    @NonNull
    public static String formatEndingTime(
            long nowMs,
            long positionMs,
            long durationMs,
            float speed,
            boolean is24Hour,
            @Nullable TimeZone timeZone) {
        long remainingWall = remainingWallMs(positionMs, durationMs, speed);
        if (remainingWall < MIN_REMAINING_TO_SHOW_MS) {
            return "";
        }
        Locale locale = Locale.getDefault();
        String localeTag = locale.toLanguageTag();
        TimeZone effectiveTz = timeZone != null ? timeZone : TimeZone.getDefault();
        String tzId = effectiveTz.getID();

        CachedFormatter cached = FORMATTER_CACHE.get();
        if (cached.sdf == null
                || cached.is24Hour != is24Hour
                || !localeTag.equals(cached.localeTag)
                || !tzId.equals(cached.tzId)) {
            String pattern = is24Hour ? "HH:mm" : "h:mm a";
            cached.sdf = new SimpleDateFormat(pattern, locale);
            cached.sdf.setTimeZone(effectiveTz);
            cached.is24Hour = is24Hour;
            cached.localeTag = localeTag;
            cached.tzId = tzId;
        }
        cached.scratchDate.setTime(nowMs + remainingWall);
        return cached.sdf.format(cached.scratchDate);
    }

    /** Formats remaining content duration as "-8:12" or "-1:04:20", or "" when unavailable. */
    @NonNull
    public static String formatRemaining(long positionMs, long durationMs) {
        if (durationMs <= 0L) {
            return "";
        }
        long remainingSec = Math.max(0L, (durationMs - Math.max(0L, positionMs)) / 1000L);
        if (remainingSec <= 0L) {
            return "";
        }
        long hours = remainingSec / 3600L;
        long minutes = (remainingSec % 3600L) / 60L;
        long seconds = remainingSec % 60L;
        if (hours > 0L) {
            return String.format(Locale.US, "-%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.US, "-%d:%02d", minutes, seconds);
    }
}
