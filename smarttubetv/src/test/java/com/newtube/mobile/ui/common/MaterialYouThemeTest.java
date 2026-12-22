package com.newtube.mobile.ui.common;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.view.ContextThemeWrapper;

import com.liskovsoft.smartyoutubetv2.tv.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * NEWTUBE(material-you): verifies palette look bit packing, light/dark tonal overlays,
 * Pure black layering over Material You accents, and clean theme rebuilds.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE, application = Application.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class MaterialYouThemeTest {

    @Test
    public void lookPacksNightPureBlackAndPaletteWithoutCollision() {
        for (int night : new int[] {Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES}) {
            for (boolean black : new boolean[] {false, true}) {
                for (int palette = ThemeMode.PALETTE_DEFAULT; palette <= ThemeMode.PALETTE_ROSE; palette++) {
                    int look = ThemeMode.look(night, black, palette);
                    assertEquals(night, ThemeMode.night(look));
                    assertEquals(palette, ThemeMode.paletteOf(look));
                    boolean expectBlack = black && night == Configuration.UI_MODE_NIGHT_YES;
                    assertEquals(expectBlack, (look & ThemeMode.LOOK_PURE_BLACK) != 0);
                }
            }
        }
    }

    @Test
    public void sanitizePaletteAndNamesCoverEveryPreset() {
        assertEquals(ThemeMode.PALETTE_DEFAULT, ThemeMode.sanitizePalette(-1));
        assertEquals(ThemeMode.PALETTE_DEFAULT, ThemeMode.sanitizePalette(99));
        assertEquals("default", ThemeMode.paletteName(ThemeMode.PALETTE_DEFAULT));
        assertEquals("dynamic", ThemeMode.paletteName(ThemeMode.PALETTE_DYNAMIC));
        assertEquals("ocean", ThemeMode.paletteName(ThemeMode.PALETTE_OCEAN));
        assertEquals("forest", ThemeMode.paletteName(ThemeMode.PALETTE_FOREST));
        assertEquals("sunset", ThemeMode.paletteName(ThemeMode.PALETTE_SUNSET));
        assertEquals("lavender", ThemeMode.paletteName(ThemeMode.PALETTE_LAVENDER));
        assertEquals("rose", ThemeMode.paletteName(ThemeMode.PALETTE_ROSE));
    }

    @Test
    @Config(qualifiers = "notnight")
    public void curatedLightPalettesAreDistinctFromClassicAndEachOther() {
        Set<Integer> backgrounds = new HashSet<>();
        Set<Integer> accents = new HashSet<>();
        int[] palettes = {
                ThemeMode.PALETTE_DEFAULT,
                ThemeMode.PALETTE_OCEAN,
                ThemeMode.PALETTE_FOREST,
                ThemeMode.PALETTE_SUNSET,
                ThemeMode.PALETTE_LAVENDER,
                ThemeMode.PALETTE_ROSE
        };
        for (int palette : palettes) {
            Context screen = buildScreen(palette, false);
            backgrounds.add(ThemeMode.color(screen, R.attr.newtubeColorBackground));
            accents.add(ThemeMode.color(screen, R.attr.colorAccent));
            assertEquals(palette, ThemeMode.currentPalette(screen.getTheme()));
        }
        assertEquals("all light backgrounds should be distinct", palettes.length, backgrounds.size());
        assertEquals("all light accents should be distinct", palettes.length, accents.size());
    }

    @Test
    @Config(qualifiers = "night")
    public void curatedDarkPalettesAreDistinctAndKeepAccentsWithPureBlack() {
        int[] curated = {
                ThemeMode.PALETTE_OCEAN,
                ThemeMode.PALETTE_FOREST,
                ThemeMode.PALETTE_SUNSET,
                ThemeMode.PALETTE_LAVENDER,
                ThemeMode.PALETTE_ROSE
        };
        Set<Integer> backgrounds = new HashSet<>();
        for (int palette : curated) {
            Context dark = buildScreen(palette, false);
            int darkBg = ThemeMode.color(dark, R.attr.newtubeColorBackground);
            int darkAccent = ThemeMode.color(dark, R.attr.colorAccent);
            backgrounds.add(darkBg);
            assertNotEquals(0xFF0F0F0F, darkBg);

            Context amoled = buildScreen(palette, true);
            assertEquals(0xFF000000, ThemeMode.color(amoled, R.attr.newtubeColorBackground));
            assertEquals(0xFF121212, ThemeMode.color(amoled, R.attr.newtubeColorSurface));
            assertEquals("Pure black must preserve palette accent", darkAccent,
                    ThemeMode.color(amoled, R.attr.colorAccent));
            assertEquals(palette, ThemeMode.currentPalette(amoled.getTheme()));
            assertTrue((ThemeMode.currentLook(amoled) & ThemeMode.LOOK_PURE_BLACK) != 0);
        }
        assertEquals("all dark backgrounds should be distinct", curated.length, backgrounds.size());
    }

    @Test
    @Config(qualifiers = "night")
    public void applyPaletteFollowsSelectedPaletteAndResetsOnRebuild() {
        Context app = RuntimeEnvironment.getApplication();
        try {
            ThemeMode.setPalette(app, ThemeMode.PALETTE_LAVENDER);
            ThemeMode.setPureBlack(app, true);
            Context screen = new ContextThemeWrapper(app, R.style.Theme_NewTube);
            ThemeMode.applyPalette(screen);

            assertEquals(0xFF000000, ThemeMode.color(screen, R.attr.newtubeColorBackground));
            assertEquals(0xFFCFBCFF, ThemeMode.color(screen, R.attr.colorAccent));
            assertEquals(ThemeMode.PALETTE_LAVENDER, ThemeMode.paletteOf(ThemeMode.currentLook(screen)));

            Context rebuilt = buildScreen(ThemeMode.PALETTE_DEFAULT, false);
            assertEquals(0xFF0F0F0F, ThemeMode.color(rebuilt, R.attr.newtubeColorBackground));
            assertEquals(0xFFFFFFFF, ThemeMode.color(rebuilt, R.attr.colorAccent));
            assertEquals(ThemeMode.PALETTE_DEFAULT, ThemeMode.paletteOf(ThemeMode.currentLook(rebuilt)));
        } finally {
            ThemeMode.setPureBlack(app, false);
            ThemeMode.setPalette(app, ThemeMode.PALETTE_DEFAULT);
        }
    }

    private static Context buildScreen(int palette, boolean pureBlack) {
        Context app = RuntimeEnvironment.getApplication();
        List<Integer> styles = Collections.singletonList(R.style.Theme_NewTube);
        Resources.Theme theme = ThemeMode.buildTheme(app.getResources(), null, styles, pureBlack, palette);
        return new ContextThemeWrapper(app, 0) {
            @Override
            public Resources.Theme getTheme() {
                return theme;
            }
        };
    }
}
