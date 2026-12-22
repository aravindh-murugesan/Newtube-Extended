package com.newtube.mobile.ui.common;

import android.app.Activity;
import android.app.Application;
import android.app.UiModeManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Color;
import android.os.Build;
import android.util.TypedValue;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;

import com.liskovsoft.smartyoutubetv2.common.misc.MotherActivity;
import com.liskovsoft.smartyoutubetv2.common.misc.NetPath;
import com.liskovsoft.smartyoutubetv2.tv.R;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * NEWTUBE(theme): Settings > User interface > Theme - System default / Light / Dark (issue #8).
 *
 * <p>The palette is a resource split (values/ light, values-night/ dark), so choosing a side is
 * choosing the night bit of each screen's configuration:</p>
 * <ul>
 *     <li>every screen gets it as a configuration override when it is created
 *     ({@link MotherActivity#setNightModeSource}); System default sets none;</li>
 *     <li>{@link AppCompatDelegate#setDefaultNightMode} gets the same mode. Our screens are not
 *     AppCompat activities, but Material's BottomSheetDialog and AlertDialog are AppCompat
 *     dialogs, and each one "applies" AppCompat's night mode to the resources of the screen it
 *     opens on - with a different mode it would flip the screen under it back;</li>
 *     <li>on Android 12+ {@link UiModeManager#setApplicationNightMode} gets it too, which is what
 *     themes the system's launch splash (otherwise a Dark user on a light phone would see a white
 *     splash on every cold start).</li>
 * </ul>
 *
 * <p>Screens already open when the side changes (the setting, or the system switching while on
 * System default) are rebuilt by {@link MobileActivity#checkTheme}: recreated, except the player,
 * which re-colours its watch page in place so the video never stops.</p>
 *
 * <p>Pure black (issues #73, #74) rides on the dark side: when it is on and a screen is dark (Dark,
 * or System default while the system is dark), {@link #applyPalette} lays
 * {@code ThemeOverlay.NewTube.PureBlack} over the screen's theme before its window and views
 * exist. The page colours are theme attributes ({@code attrs_mobile.xml}), so that one overlay
 * reaches the window, every view, and every sheet, dialog and menu opened from the screen (their
 * themes are copies of its theme). A screen's look is its night bits plus {@link #LOOK_PURE_BLACK};
 * {@link MobileActivity#checkTheme} rebuilds a screen whose look is not the wanted one, the same way
 * as for a day/night switch.</p>
 */
public final class ThemeMode {
    public static final int SYSTEM = 0;
    public static final int LIGHT = 1;
    public static final int DARK = 2;

    /** NEWTUBE(material-you): selectable color palettes layered under Pure black. */
    public static final int PALETTE_DEFAULT = 0;
    public static final int PALETTE_DYNAMIC = 1;
    public static final int PALETTE_OCEAN = 2;
    public static final int PALETTE_FOREST = 3;
    public static final int PALETTE_SUNSET = 4;
    public static final int PALETTE_LAVENDER = 5;
    public static final int PALETTE_ROSE = 6;
    public static final int PALETTE_AMBER = 7;
    public static final int PALETTE_TEAL = 8;
    public static final int PALETTE_CRIMSON = 9;
    public static final int PALETTE_NORD = 10;
    public static final int PALETTE_MONOCHROME = 11;
    public static final int PALETTE_CUSTOM = 12;

    public static final int DEFAULT_CUSTOM_ACCENT = 0xFF7C4DFF;
    public static final int[] CUSTOM_ACCENT_SWATCHES = {
            0xFF2979FF, // Electric Blue
            0xFF00BFA5, // Vibrant Teal
            0xFF00C853, // Emerald
            0xFFAEEA00, // Lime
            0xFFFFAB00, // Amber
            0xFFFF6D00, // Tangerine
            0xFFFF3D00, // Coral Red
            0xFFE91E63, // Hot Pink
            0xFFAA00FF, // Orchid
            0xFF7C4DFF, // Deep Violet
            0xFF546E7A, // Blue Slate
            0xFF8D6E63, // Espresso
    };

    private static final String PREFS = "newtube_theme";
    private static final String KEY_MODE = "mode";
    private static final String KEY_PURE_BLACK = "pure_black";
    private static final String KEY_PALETTE = "palette";
    private static final String KEY_EXPRESSIVE = "expressive";
    private static final String KEY_CUSTOM_ACCENT = "custom_accent";

    /**
     * Set in a look ({@link #desiredLook}) on top of the night bits when the screen is pure black.
     * Outside {@link Configuration#UI_MODE_NIGHT_MASK}, so {@link #night} recovers the night bits.
     */
    static final int LOOK_PURE_BLACK = 0x100;
    /** Set in a look when M3 Expressive accents are active on a non-Classic palette. */
    static final int LOOK_EXPRESSIVE = 0x200;
    /** Palette id packed outside night bits, {@link #LOOK_PURE_BLACK}, and {@link #LOOK_EXPRESSIVE}. */
    static final int LOOK_PALETTE_SHIFT = 12;
    static final int LOOK_PALETTE_MASK = 0xF << LOOK_PALETTE_SHIFT;

    private static volatile int sMode = SYSTEM;
    private static volatile boolean sPureBlack;
    private static volatile int sPalette = PALETTE_DEFAULT;
    private static volatile boolean sExpressive = true;
    private static volatile int sCustomAccent = DEFAULT_CUSTOM_ACCENT;
    private static final List<WeakReference<MobileActivity>> sScreens = new ArrayList<>();

    private ThemeMode() {
    }

    /**
     * Startup, before any screen exists. The first run of a version with this setting picks its
     * default: System default for a new install, Dark for an install upgrading from the dark-only
     * app, so nobody's app changes colour on update.
     *
     * @param existingInstall this install ran an earlier version (see {@link #isExistingInstall})
     */
    public static void init(@NonNull Application app, boolean existingInstall) {
        SharedPreferences prefs = prefs(app);
        if (!prefs.contains(KEY_MODE)) {
            int initial = existingInstall ? DARK : SYSTEM;
            prefs.edit().putInt(KEY_MODE, initial).apply();
            NetPath.log("theme default mode=" + name(initial) + " existing=" + (existingInstall ? "y" : "n"));
        }
        sMode = sanitize(prefs.getInt(KEY_MODE, SYSTEM));
        sPureBlack = prefs.getBoolean(KEY_PURE_BLACK, false);
        sPalette = sanitizePalette(prefs.getInt(KEY_PALETTE, PALETTE_DEFAULT));
        sExpressive = prefs.getBoolean(KEY_EXPRESSIVE, true);
        sCustomAccent = 0xFF000000 | prefs.getInt(KEY_CUSTOM_ACCENT, DEFAULT_CUSTOM_ACCENT);
        MotherActivity.setNightModeSource(context -> forcedNight(sMode));
        applyProcessWide(app, sMode);
    }

    /**
     * An install that ran an earlier version: the one-time migrations file already holds entries
     * (every version since 2026-07 writes one on its first launch), or the package was updated in
     * place since it was installed. Must be read before this launch's own migrations write.
     */
    public static boolean isExistingInstall(@NonNull Context context, @NonNull SharedPreferences migrations) {
        if (!migrations.getAll().isEmpty()) {
            return true;
        }
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return info.lastUpdateTime > info.firstInstallTime;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return false;
        }
    }

    public static int get() {
        return sMode;
    }

    /** The Theme setting's choice: saved, applied, and every open screen brought over to it. */
    public static void set(@NonNull Context context, int mode) {
        mode = sanitize(mode);
        if (mode == sMode) {
            return;
        }
        sMode = mode;
        Context app = context.getApplicationContext();
        prefs(app).edit().putInt(KEY_MODE, mode).apply();
        NetPath.log("theme set mode=" + name(mode));
        applyProcessWide(app, mode);
        for (MobileActivity screen : liveScreens()) {
            screen.checkTheme();
        }
    }

    public static boolean isPureBlack() {
        return sPureBlack;
    }

    /**
     * The Pure black switch: saved, and every open screen brought over to it. Only screens on the
     * dark side change; a light one already shows what it should.
     */
    public static void setPureBlack(@NonNull Context context, boolean on) {
        if (on == sPureBlack) {
            return;
        }
        sPureBlack = on;
        prefs(context.getApplicationContext()).edit().putBoolean(KEY_PURE_BLACK, on).apply();
        NetPath.log("theme set pure-black=" + (on ? "y" : "n"));
        for (MobileActivity screen : liveScreens()) {
            screen.checkTheme();
        }
    }

    public static boolean isDynamicColorSupported() {
        return Build.VERSION.SDK_INT >= 31;
    }

    public static int getPalette() {
        return sPalette;
    }

    /** Select a Material You palette overlay and bring every open screen over to it. */
    public static void setPalette(@NonNull Context context, int palette) {
        palette = sanitizePalette(palette);
        if (palette == sPalette) {
            return;
        }
        sPalette = palette;
        prefs(context.getApplicationContext()).edit().putInt(KEY_PALETTE, palette).apply();
        NetPath.log("theme set palette=" + paletteName(palette));
        for (MobileActivity screen : liveScreens()) {
            screen.checkTheme();
        }
    }

    public static boolean isExpressive() {
        return sExpressive;
    }

    /** Toggle M3 Expressive accent promotion (primary buttons, progress bars, island pill, wordmark). */
    public static void setExpressive(@NonNull Context context, boolean expressive) {
        if (expressive == sExpressive) {
            return;
        }
        sExpressive = expressive;
        prefs(context.getApplicationContext()).edit().putBoolean(KEY_EXPRESSIVE, expressive).apply();
        NetPath.log("theme set expressive=" + (expressive ? "y" : "n"));
        for (MobileActivity screen : liveScreens()) {
            screen.checkTheme();
        }
    }

    public static int getCustomAccent() {
        return sCustomAccent;
    }

    /** Save a custom seed hex color, activate the Custom palette, and refresh open screens. */
    public static void setCustomAccent(@NonNull Context context, int color) {
        int opaque = 0xFF000000 | color;
        boolean colorChanged = opaque != sCustomAccent;
        boolean paletteChanged = sPalette != PALETTE_CUSTOM;
        if (!colorChanged && !paletteChanged) {
            return;
        }
        sCustomAccent = opaque;
        sPalette = PALETTE_CUSTOM;
        prefs(context.getApplicationContext()).edit()
                .putInt(KEY_CUSTOM_ACCENT, opaque)
                .putInt(KEY_PALETTE, PALETTE_CUSTOM)
                .apply();
        NetPath.log("theme set custom-accent=" + formatHexColor(opaque));
        for (MobileActivity screen : liveScreens()) {
            if (!paletteChanged) {
                screen.onThemeChanged(desiredNight(screen));
            } else {
                screen.checkTheme();
            }
        }
    }

    static int effectivePalette(int palette) {
        int sanitized = sanitizePalette(palette);
        if (sanitized == PALETTE_DYNAMIC && !isDynamicColorSupported()) {
            return PALETTE_DEFAULT;
        }
        return sanitized;
    }

    static int paletteOverlayRes(int palette) {
        switch (effectivePalette(palette)) {
            case PALETTE_DYNAMIC:
                return R.style.ThemeOverlay_NewTube_Palette_Dynamic;
            case PALETTE_OCEAN:
                return R.style.ThemeOverlay_NewTube_Palette_Ocean;
            case PALETTE_FOREST:
                return R.style.ThemeOverlay_NewTube_Palette_Forest;
            case PALETTE_SUNSET:
                return R.style.ThemeOverlay_NewTube_Palette_Sunset;
            case PALETTE_LAVENDER:
                return R.style.ThemeOverlay_NewTube_Palette_Lavender;
            case PALETTE_ROSE:
                return R.style.ThemeOverlay_NewTube_Palette_Rose;
            case PALETTE_AMBER:
                return R.style.ThemeOverlay_NewTube_Palette_Amber;
            case PALETTE_TEAL:
                return R.style.ThemeOverlay_NewTube_Palette_Teal;
            case PALETTE_CRIMSON:
                return R.style.ThemeOverlay_NewTube_Palette_Crimson;
            case PALETTE_NORD:
                return R.style.ThemeOverlay_NewTube_Palette_Nord;
            case PALETTE_MONOCHROME:
                return R.style.ThemeOverlay_NewTube_Palette_Monochrome;
            case PALETTE_CUSTOM:
                return R.style.ThemeOverlay_NewTube_Palette_Custom;
            default:
                return 0;
        }
    }

    /** The look a screen should be drawn with now: night, pure black, palette, and expressive flag. */
    public static int desiredLook(@NonNull Context context) {
        return look(desiredNight(context), sPureBlack, effectivePalette(sPalette), sExpressive);
    }

    /** The look a themed context resolves with now: night, pure black, palette, and expressive flag. */
    public static int currentLook(@NonNull Context context) {
        Resources.Theme theme = context.getTheme();
        return currentNight(context)
                | (hasPureBlack(theme) ? LOOK_PURE_BLACK : 0)
                | (hasExpressive(theme) ? LOOK_EXPRESSIVE : 0)
                | (currentPalette(theme) << LOOK_PALETTE_SHIFT);
    }

    /** The night bits of a look. */
    static int night(int look) {
        return look & Configuration.UI_MODE_NIGHT_MASK;
    }

    /** The palette id of a look. */
    static int paletteOf(int look) {
        return (look & LOOK_PALETTE_MASK) >>> LOOK_PALETTE_SHIFT;
    }

    /** Whether M3 Expressive accents are active in a look. */
    static boolean isExpressiveOf(int look) {
        return (look & LOOK_EXPRESSIVE) != 0;
    }

    /** Pure black is a dark-side setting: the light side never gets it. */
    static int look(int night, boolean pureBlack) {
        return night | (pureBlack && night == Configuration.UI_MODE_NIGHT_YES ? LOOK_PURE_BLACK : 0);
    }

    /** Look value encoding night mode, dark-side pure black, and active color palette. */
    static int look(int night, boolean pureBlack, int palette) {
        return look(night, pureBlack, palette, false);
    }

    /** Full look value encoding night mode, pure black, palette, and non-Classic expressive accents. */
    static int look(int night, boolean pureBlack, int palette, boolean expressive) {
        int sanitized = sanitizePalette(palette);
        int expressiveBit = (expressive && sanitized != PALETTE_DEFAULT) ? LOOK_EXPRESSIVE : 0;
        return look(night, pureBlack) | expressiveBit | (sanitized << LOOK_PALETTE_SHIFT);
    }

    /**
     * Lays the selected Material You palette, optional Expressive overlay, and pure-black overlay
     * over a theme that doesn't have them yet. Layering order:
     * Base -> Palette -> Expressive (optional) -> PureBlack (optional dark-side only).
     */
    public static void applyPalette(@NonNull Context context) {
        int palette = effectivePalette(sPalette);
        Resources.Theme theme = context.getTheme();
        if (palette != PALETTE_DEFAULT && currentPalette(theme) != palette) {
            int overlay = paletteOverlayRes(palette);
            if (overlay != 0) {
                theme.applyStyle(overlay, true);
            }
        }
        if (wantsExpressive(palette) && !hasExpressive(theme)) {
            theme.applyStyle(R.style.ThemeOverlay_NewTube_Expressive, true);
        }
        if (wantsPureBlack(context) && !hasPureBlack(theme)) {
            theme.applyStyle(R.style.ThemeOverlay_NewTube_PureBlack, true);
        }
    }

    private static boolean wantsPureBlack(@NonNull Context context) {
        return (look(currentNight(context), sPureBlack) & LOOK_PURE_BLACK) != 0;
    }

    private static boolean wantsExpressive(int effectivePalette) {
        return sExpressive && effectivePalette != PALETTE_DEFAULT;
    }

    /**
     * Rebuilds a live screen's theme from scratch to avoid Android 15's ThemeKey dedup bug.
     */
    static void rebuildTheme(@NonNull MobileActivity screen, boolean pureBlack, int palette, boolean expressive) {
        Resources.Theme fresh = buildTheme(screen.getResources(), screen.getBaseContext().getTheme(),
                screen.getAppliedThemeStyles(), pureBlack, palette, expressive);
        screen.getTheme().setTo(fresh);
    }

    static Resources.Theme buildTheme(@NonNull Resources res, Resources.Theme base, @NonNull List<Integer> styles,
                                      boolean pureBlack) {
        return buildTheme(res, base, styles, pureBlack, PALETTE_DEFAULT, false);
    }

    static Resources.Theme buildTheme(@NonNull Resources res, Resources.Theme base, @NonNull List<Integer> styles,
                                      boolean pureBlack, int palette) {
        return buildTheme(res, base, styles, pureBlack, palette, false);
    }

    static Resources.Theme buildTheme(@NonNull Resources res, Resources.Theme base, @NonNull List<Integer> styles,
                                      boolean pureBlack, int palette, boolean expressive) {
        Resources.Theme fresh = res.newTheme();
        if (base != null) {
            fresh.setTo(base);
        }
        for (int style : styles) {
            fresh.applyStyle(style, true);
        }
        int effective = effectivePalette(palette);
        int overlay = paletteOverlayRes(effective);
        if (overlay != 0) {
            fresh.applyStyle(overlay, true);
        }
        if (expressive && effective != PALETTE_DEFAULT) {
            fresh.applyStyle(R.style.ThemeOverlay_NewTube_Expressive, true);
        }
        if (pureBlack) {
            fresh.applyStyle(R.style.ThemeOverlay_NewTube_PureBlack, true);
        }
        return fresh;
    }

    /** A page colour of the context's theme (attrs_mobile.xml), with runtime derivation for Custom palette. */
    public static int color(@NonNull Context context, int attr) {
        Resources.Theme theme = context.getTheme();
        if (currentPalette(theme) == PALETTE_CUSTOM) {
            boolean dark = currentNight(context) == Configuration.UI_MODE_NIGHT_YES;
            boolean pureBlack = hasPureBlack(theme);
            boolean expressive = hasExpressive(theme);
            Integer derived = customTonalColorOrNull(attr, sCustomAccent, dark, pureBlack, expressive);
            if (derived != null) {
                return derived;
            }
        }
        TypedValue value = new TypedValue();
        if (theme.resolveAttribute(attr, value, true)) {
            if (value.type >= TypedValue.TYPE_FIRST_COLOR_INT
                    && value.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                return value.data;
            }
            if (value.resourceId != 0) {
                return ContextCompat.getColor(context, value.resourceId);
            }
        }
        return Color.BLACK;
    }

    /** Returns true when the context is using an expressive non-Classic, non-Monochrome palette. */
    public static boolean usesExpressiveWordmarkTint(@NonNull Context context) {
        Resources.Theme theme = context.getTheme();
        int palette = currentPalette(theme);
        return hasExpressive(theme) && palette != PALETTE_DEFAULT && palette != PALETTE_MONOCHROME;
    }

    /** Parses #RRGGBB, RRGGBB, #RGB, or RGB into an opaque ARGB color int, or null if invalid. */
    public static Integer parseHexColor(String input) {
        if (input == null) {
            return null;
        }
        String s = input.trim();
        if (s.startsWith("#")) {
            s = s.substring(1);
        }
        if (s.length() == 3) {
            char r = s.charAt(0);
            char g = s.charAt(1);
            char b = s.charAt(2);
            s = "" + r + r + g + g + b + b;
        }
        if (s.length() != 6) {
            return null;
        }
        try {
            return 0xFF000000 | Integer.parseInt(s, 16);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static String formatHexColor(int color) {
        return String.format(java.util.Locale.US, "#%06X", (0x00FFFFFF & color));
    }

    /** Picks dark (#111111) or white (#FFFFFF) foreground ink based on WCAG relative luminance. */
    public static int contrastTextColor(int background) {
        double r = linearize(((background >> 16) & 0xFF) / 255.0);
        double g = linearize(((background >> 8) & 0xFF) / 255.0);
        double b = linearize((background & 0xFF) / 255.0);
        double lum = 0.2126 * r + 0.7152 * g + 0.0722 * b;
        return lum > 0.42 ? 0xFF111111 : 0xFFFFFFFF;
    }

    private static double linearize(double c) {
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** Derives a harmonious M3 tonal color for {@code attr} from any user-picked {@code seed} color. */
    public static int customTonalColor(int attr, int seed, boolean dark, boolean pureBlack, boolean expressive) {
        Integer color = customTonalColorOrNull(attr, seed, dark, pureBlack, expressive);
        return color != null ? color : Color.BLACK;
    }

    private static Integer customTonalColorOrNull(int attr, int seed, boolean dark, boolean pureBlack, boolean expressive) {
        int accent = dark ? shiftLightness(seed, 0.78f, 0.82f) : shiftLightness(seed, 0.42f, 0.85f);
        int onAccent = dark ? shiftLightness(seed, 0.16f, 0.80f) : contrastTextColor(accent);
        if (dark && contrastTextColor(accent) != 0xFF111111) {
            onAccent = contrastTextColor(accent);
        }
        int bg = dark
                ? (pureBlack ? 0xFF000000 : blend(0xFF0D0E10, accent, 0.07f))
                : blend(0xFFFFFFFF, accent, 0.04f);

        if (attr == R.attr.colorAccent || attr == R.attr.colorPrimary || attr == R.attr.colorControlActivated) {
            return accent;
        }
        if (attr == R.attr.colorPrimaryDark) {
            return dark ? shiftLightness(seed, 0.68f, 0.82f) : shiftLightness(seed, 0.34f, 0.85f);
        }
        if (attr == R.attr.newtubeColorOnAccent) {
            return onAccent;
        }
        if (attr == R.attr.colorSecondary) {
            return dark ? shiftLightness(seed, 0.76f, 0.35f) : shiftLightness(seed, 0.38f, 0.35f);
        }
        if (attr == R.attr.newtubeColorSecondaryContainer) {
            return dark ? shiftLightness(seed, 0.28f, 0.55f) : blend(0xFFFFFFFF, accent, 0.18f);
        }
        if (attr == R.attr.newtubeColorOnSecondaryContainer) {
            return dark ? shiftLightness(seed, 0.88f, 0.75f) : shiftLightness(seed, 0.16f, 0.70f);
        }
        if (attr == R.attr.newtubeColorTonalPill) {
            return dark
                    ? (pureBlack ? 0xFF222222 : blend(0xFF141518, accent, 0.14f))
                    : blend(0xFFFFFFFF, accent, 0.11f);
        }
        if (attr == R.attr.newtubeColorOutline) {
            return ((dark ? 0x33 : 0x29) << 24) | (accent & 0x00FFFFFF);
        }
        if (attr == R.attr.newtubeColorBackground) {
            return bg;
        }
        if (attr == R.attr.newtubeColorBackgroundScrim) {
            return (0x66 << 24) | (bg & 0x00FFFFFF);
        }
        if (attr == R.attr.newtubeColorNavigationBar) {
            return dark
                    ? (pureBlack ? 0xFF000000 : blend(0xFF101114, accent, 0.09f))
                    : blend(0xFFFFFFFF, accent, 0.06f);
        }
        if (attr == R.attr.newtubeColorSurface) {
            return dark
                    ? (pureBlack ? 0xFF121212 : blend(0xFF141518, accent, 0.11f))
                    : blend(0xFFFFFFFF, accent, 0.08f);
        }
        if (attr == R.attr.newtubeColorCard || attr == R.attr.newtubeColorCommentParent) {
            return dark
                    ? (pureBlack ? 0xFF1A1A1A : blend(0xFF1A1C20, accent, 0.14f))
                    : blend(0xFFFFFFFF, accent, 0.12f);
        }
        if (attr == R.attr.newtubeColorField) {
            return dark
                    ? (pureBlack ? 0xFF1A1A1A : blend(0xFF16181C, accent, 0.12f))
                    : blend(0xFFFFFFFF, accent, 0.12f);
        }
        if (attr == R.attr.newtubeColorPrimaryButton) {
            return expressive ? accent : (dark ? 0xFFF1F1F1 : 0xFF0F0F0F);
        }
        if (attr == R.attr.newtubeColorOnPrimaryButton) {
            return expressive ? onAccent : (dark ? 0xFF0F0F0F : 0xFFFFFFFF);
        }
        if (attr == R.attr.newtubeColorProgress) {
            return expressive ? accent : 0xFFFF0033;
        }
        return null;
    }

    private static int blend(int base, int overlay, float t) {
        float inv = 1f - t;
        int r = Math.round(((base >> 16) & 0xFF) * inv + ((overlay >> 16) & 0xFF) * t);
        int g = Math.round(((base >> 8) & 0xFF) * inv + ((overlay >> 8) & 0xFF) * t);
        int b = Math.round((base & 0xFF) * inv + (overlay & 0xFF) * t);
        return 0xFF000000 | (clampByte(r) << 16) | (clampByte(g) << 8) | clampByte(b);
    }

    /** Converts RGB -> HSL, replaces lightness (clamping saturation), and converts back to opaque ARGB. */
    private static int shiftLightness(int rgb, float targetL, float maxS) {
        float r = ((rgb >> 16) & 0xFF) / 255f;
        float g = ((rgb >> 8) & 0xFF) / 255f;
        float b = (rgb & 0xFF) / 255f;
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float d = max - min;
        float h = 0f;
        float s = 0f;
        float l = (max + min) / 2f;
        if (d > 1e-5f) {
            s = l > 0.5f ? d / (2f - max - min) : d / (max + min);
            if (max == r) {
                h = ((g - b) / d) + (g < b ? 6f : 0f);
            } else if (max == g) {
                h = ((b - r) / d) + 2f;
            } else {
                h = ((r - g) / d) + 4f;
            }
            h /= 6f;
        }
        s = Math.min(s, maxS);
        return hslToRgb(h, s, targetL);
    }

    private static int hslToRgb(float h, float s, float l) {
        if (s <= 1e-5f) {
            int v = clampByte(Math.round(l * 255f));
            return 0xFF000000 | (v << 16) | (v << 8) | v;
        }
        float q = l < 0.5f ? l * (1f + s) : l + s - l * s;
        float p = 2f * l - q;
        int r = clampByte(Math.round(hueToRgb(p, q, h + 1f / 3f) * 255f));
        int g = clampByte(Math.round(hueToRgb(p, q, h) * 255f));
        int b = clampByte(Math.round(hueToRgb(p, q, h - 1f / 3f) * 255f));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static float hueToRgb(float p, float q, float t) {
        if (t < 0f) t += 1f;
        if (t > 1f) t -= 1f;
        if (t < 1f / 6f) return p + (q - p) * 6f * t;
        if (t < 1f / 2f) return q;
        if (t < 2f / 3f) return p + (q - p) * (2f / 3f - t) * 6f;
        return p;
    }

    private static int clampByte(int v) {
        return Math.max(0, Math.min(255, v));
    }

    private static boolean hasPureBlack(@NonNull Resources.Theme theme) {
        TypedValue value = new TypedValue();
        return theme.resolveAttribute(R.attr.newtubePureBlack, value, true)
                && value.type == TypedValue.TYPE_INT_BOOLEAN && value.data != 0;
    }

    static boolean hasExpressive(@NonNull Resources.Theme theme) {
        TypedValue value = new TypedValue();
        return theme.resolveAttribute(R.attr.newtubeExpressive, value, true)
                && value.type == TypedValue.TYPE_INT_BOOLEAN && value.data != 0;
    }

    static int currentPalette(@NonNull Resources.Theme theme) {
        TypedValue value = new TypedValue();
        if (theme.resolveAttribute(R.attr.newtubePalette, value, true)
                && value.type >= TypedValue.TYPE_FIRST_INT
                && value.type <= TypedValue.TYPE_LAST_INT) {
            return sanitizePalette(value.data);
        }
        return PALETTE_DEFAULT;
    }

    /**
     * The night bits a screen should be drawn with now: the forced side, or on System default the
     * system's, read off the application (never a screen, whose own configuration may still carry
     * the override it was created with).
     */
    public static int desiredNight(@NonNull Context context) {
        int forced = forcedNight(sMode);
        if (forced != Configuration.UI_MODE_NIGHT_UNDEFINED) {
            return forced;
        }
        int system = context.getApplicationContext().getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return system == Configuration.UI_MODE_NIGHT_YES ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO;
    }

    /** The night bits a context's resources resolve with now. */
    public static int currentNight(@NonNull Context context) {
        int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO;
    }

    public static boolean isLight(@NonNull Context context) {
        return currentNight(context) != Configuration.UI_MODE_NIGHT_YES;
    }

    /**
     * Brings a screen that is NOT recreated (the player) to {@code night}: its resources and its
     * theme, so what it inflates from here on - sheets, rows, the refreshed watch page - resolves
     * to that side, pure black or not ({@link #rebuildTheme}). The framework rebuilds a screen's
     * resources from the override it was created with on every later configuration change, so this is re-run after each one (see
     * {@link MobileActivity#checkTheme}). The same technique AppCompat uses for activities that
     * handle uiMode themselves.
     */
    @SuppressWarnings("deprecation")
    public static void syncResources(@NonNull Activity activity, int night) {
        Resources res = activity.getResources();
        Configuration current = res.getConfiguration();
        if ((current.uiMode & Configuration.UI_MODE_NIGHT_MASK) != night) {
            Configuration updated = new Configuration(current);
            updated.uiMode = (updated.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | night;
            res.updateConfiguration(updated, null);
            if (Build.VERSION.SDK_INT >= 29) {
                activity.getTheme().rebase(); // re-applies the overlays too, in order
            } else {
                int themeRes = manifestTheme(activity); // resets the page colours to the palette
                if (themeRes != 0) {
                    activity.getTheme().applyStyle(themeRes, true);
                }
            }
        }
        boolean pureBlack = wantsPureBlack(activity);
        int palette = effectivePalette(sPalette);
        boolean expressive = wantsExpressive(palette);
        if (hasPureBlack(activity.getTheme()) != pureBlack
                || currentPalette(activity.getTheme()) != palette
                || hasExpressive(activity.getTheme()) != expressive) {
            if (activity instanceof MobileActivity) {
                rebuildTheme((MobileActivity) activity, pureBlack, palette, expressive);
            } else {
                applyPalette(activity);
            }
        }
    }

    static void register(@NonNull MobileActivity screen) {
        synchronized (sScreens) {
            prune();
            sScreens.add(new WeakReference<>(screen));
        }
    }

    static void unregister(@NonNull MobileActivity screen) {
        synchronized (sScreens) {
            for (int i = sScreens.size() - 1; i >= 0; i--) {
                MobileActivity live = sScreens.get(i).get();
                if (live == null || live == screen) {
                    sScreens.remove(i);
                }
            }
        }
    }

    private static List<MobileActivity> liveScreens() {
        List<MobileActivity> screens = new ArrayList<>();
        synchronized (sScreens) {
            prune();
            for (WeakReference<MobileActivity> ref : sScreens) {
                MobileActivity screen = ref.get();
                if (screen != null) {
                    screens.add(screen);
                }
            }
        }
        return screens;
    }

    private static void prune() {
        for (int i = sScreens.size() - 1; i >= 0; i--) {
            if (sScreens.get(i).get() == null) {
                sScreens.remove(i);
            }
        }
    }

    /** {@link Configuration#UI_MODE_NIGHT_YES}/{@code NO} for a forced side, UNDEFINED for System default. */
    static int forcedNight(int mode) {
        switch (mode) {
            case LIGHT:
                return Configuration.UI_MODE_NIGHT_NO;
            case DARK:
                return Configuration.UI_MODE_NIGHT_YES;
            default:
                return Configuration.UI_MODE_NIGHT_UNDEFINED;
        }
    }

    static int appCompatMode(int mode) {
        switch (mode) {
            case LIGHT:
                return AppCompatDelegate.MODE_NIGHT_NO;
            case DARK:
                return AppCompatDelegate.MODE_NIGHT_YES;
            default:
                return AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
        }
    }

    private static void applyProcessWide(Context app, int mode) {
        AppCompatDelegate.setDefaultNightMode(appCompatMode(mode));
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                UiModeManager uiModeManager = app.getSystemService(UiModeManager.class);
                if (uiModeManager != null) {
                    uiModeManager.setApplicationNightMode(mode == LIGHT ? UiModeManager.MODE_NIGHT_NO
                            : mode == DARK ? UiModeManager.MODE_NIGHT_YES : UiModeManager.MODE_NIGHT_AUTO);
                }
            } catch (RuntimeException e) {
                // Only the launch splash depends on it; the screens have their own override.
                NetPath.log("theme app-night-mode failed " + e.getClass().getSimpleName());
            }
        }
    }

    private static int manifestTheme(Activity activity) {
        try {
            ActivityInfo info = activity.getPackageManager().getActivityInfo(activity.getComponentName(), 0);
            return info.getThemeResource();
        } catch (PackageManager.NameNotFoundException e) {
            return 0;
        }
    }

    private static int sanitize(int mode) {
        return mode == LIGHT || mode == DARK ? mode : SYSTEM;
    }

    static int sanitizePalette(int palette) {
        return palette >= PALETTE_DEFAULT && palette <= PALETTE_CUSTOM ? palette : PALETTE_DEFAULT;
    }

    static String name(int mode) {
        return mode == LIGHT ? "light" : mode == DARK ? "dark" : "system";
    }

    static String paletteName(int palette) {
        switch (sanitizePalette(palette)) {
            case PALETTE_DYNAMIC:
                return "dynamic";
            case PALETTE_OCEAN:
                return "ocean";
            case PALETTE_FOREST:
                return "forest";
            case PALETTE_SUNSET:
                return "sunset";
            case PALETTE_LAVENDER:
                return "lavender";
            case PALETTE_ROSE:
                return "rose";
            case PALETTE_AMBER:
                return "amber";
            case PALETTE_TEAL:
                return "teal";
            case PALETTE_CRIMSON:
                return "crimson";
            case PALETTE_NORD:
                return "nord";
            case PALETTE_MONOCHROME:
                return "monochrome";
            case PALETTE_CUSTOM:
                return "custom";
            default:
                return "default";
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
