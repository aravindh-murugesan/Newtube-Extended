package com.newtube.mobile.ui.common;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * NEWTUBE(nav-island): persistent choice between the classic edge-to-edge bottom navigation bar
 * and a floating pill ("island") navigation bar that lets feed content scroll behind it.
 */
public final class NavBarStylePrefs {

    public static final String STYLE_CLASSIC = "classic";
    public static final String STYLE_ISLAND = "island";

    public static final int ISLAND_MARGIN_H_DP = 16;
    public static final int ISLAND_MARGIN_BOTTOM_DP = 10;
    public static final int ISLAND_ELEVATION_DP = 10;
    public static final int ISLAND_HEIGHT_FALLBACK_DP = 56;
    public static final int CLASSIC_HEIGHT_FALLBACK_DP = 56;
    public static final int ISLAND_SCROLL_CLEARANCE_DP = 12;

    private static final String PREFS_NAME = "newtube_nav_bar";
    private static final String KEY_STYLE = "style";

    private NavBarStylePrefs() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    @NonNull
    public static String getStyle(Context context) {
        return normalizeStyle(prefs(context).getString(KEY_STYLE, STYLE_CLASSIC));
    }

    public static void setStyle(Context context, String style) {
        prefs(context).edit().putString(KEY_STYLE, normalizeStyle(style)).apply();
    }

    public static boolean isIsland(Context context) {
        return isIslandStyle(getStyle(context));
    }

    public static boolean isIslandStyle(@Nullable String style) {
        return STYLE_ISLAND.equals(style);
    }

    @NonNull
    static String normalizeStyle(@Nullable String raw) {
        return STYLE_ISLAND.equals(raw) ? STYLE_ISLAND : STYLE_CLASSIC;
    }

    /**
     * Bottom padding needed on scrollable Home content so the last item clears the floating
     * island pill cleanly (0 in Classic mode where content is constrained above the bar).
     */
    public static int listBasePaddingBottomPx(@Nullable String style, int navBarHeightPx, int systemBottomInsetPx, float density) {
        if (!isIslandStyle(style)) {
            return 0;
        }
        int barH = navBarHeightPx > 0 ? navBarHeightPx : Math.round(ISLAND_HEIGHT_FALLBACK_DP * density);
        int marginB = Math.round(ISLAND_MARGIN_BOTTOM_DP * density);
        int clearance = Math.round(ISLAND_SCROLL_CLEARANCE_DP * density);
        return barH + marginB + Math.max(0, systemBottomInsetPx) + clearance;
    }

    /**
     * Total vertical offset from the container bottom to the top edge of the navigation bar,
     * used by the minimize morph target when landing above the bar.
     */
    public static int miniCardBottomOffsetPx(@Nullable String style, int navBarHeightPx, int systemBottomInsetPx, float density) {
        if (!isIslandStyle(style)) {
            return Math.round(CLASSIC_HEIGHT_FALLBACK_DP * density);
        }
        int barH = navBarHeightPx > 0 ? navBarHeightPx : Math.round(ISLAND_HEIGHT_FALLBACK_DP * density);
        int marginB = Math.round(ISLAND_MARGIN_BOTTOM_DP * density);
        return barH + marginB + Math.max(0, systemBottomInsetPx);
    }
}
