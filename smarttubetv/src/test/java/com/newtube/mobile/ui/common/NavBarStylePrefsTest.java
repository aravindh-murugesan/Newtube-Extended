package com.newtube.mobile.ui.common;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NavBarStylePrefsTest {

    @Test
    public void normalizeStyle_defaultsToClassicForNullOrUnknown() {
        assertEquals(NavBarStylePrefs.STYLE_CLASSIC, NavBarStylePrefs.normalizeStyle(null));
        assertEquals(NavBarStylePrefs.STYLE_CLASSIC, NavBarStylePrefs.normalizeStyle("pill"));
        assertEquals(NavBarStylePrefs.STYLE_CLASSIC, NavBarStylePrefs.normalizeStyle(NavBarStylePrefs.STYLE_CLASSIC));
        assertEquals(NavBarStylePrefs.STYLE_ISLAND, NavBarStylePrefs.normalizeStyle(NavBarStylePrefs.STYLE_ISLAND));
        assertFalse(NavBarStylePrefs.isIslandStyle(NavBarStylePrefs.STYLE_CLASSIC));
        assertTrue(NavBarStylePrefs.isIslandStyle(NavBarStylePrefs.STYLE_ISLAND));
    }

    @Test
    public void listBasePaddingBottomPx_isZeroForClassicAndIncludesBarMarginInsetForIsland() {
        assertEquals(0, NavBarStylePrefs.listBasePaddingBottomPx(NavBarStylePrefs.STYLE_CLASSIC, 112, 48, 2f));
        // barH (112) + marginB (10 * 2 = 20) + inset (48) + clearance (12 * 2 = 24) = 204
        assertEquals(204, NavBarStylePrefs.listBasePaddingBottomPx(NavBarStylePrefs.STYLE_ISLAND, 112, 48, 2f));
        // Fallback when bar has not been measured yet: 56 * 2 = 112
        assertEquals(204, NavBarStylePrefs.listBasePaddingBottomPx(NavBarStylePrefs.STYLE_ISLAND, 0, 48, 2f));
    }

    @Test
    public void miniCardBottomOffsetPx_matchesClassicAndFloatingIslandGeometry() {
        assertEquals(112, NavBarStylePrefs.miniCardBottomOffsetPx(NavBarStylePrefs.STYLE_CLASSIC, 160, 48, 2f));
        // barH (120) + marginB (10 * 2 = 20) + inset (48) = 188
        assertEquals(188, NavBarStylePrefs.miniCardBottomOffsetPx(NavBarStylePrefs.STYLE_ISLAND, 120, 48, 2f));
    }
}
