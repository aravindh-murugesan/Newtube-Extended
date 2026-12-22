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
    public void lookPacksNightPureBlackPaletteAndExpressiveWithoutCollision() {
        for (int night : new int[] {Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES}) {
            for (boolean black : new boolean[] {false, true}) {
                for (boolean expressive : new boolean[] {false, true}) {
                    for (int palette = ThemeMode.PALETTE_DEFAULT; palette <= ThemeMode.PALETTE_CUSTOM; palette++) {
                        int look = ThemeMode.look(night, black, palette, expressive);
                        assertEquals(night, ThemeMode.night(look));
                        assertEquals(palette, ThemeMode.paletteOf(look));
                        boolean expectBlack = black && night == Configuration.UI_MODE_NIGHT_YES;
                        assertEquals(expectBlack, (look & ThemeMode.LOOK_PURE_BLACK) != 0);
                        boolean expectExpressive = expressive && palette != ThemeMode.PALETTE_DEFAULT;
                        assertEquals(expectExpressive, ThemeMode.isExpressiveOf(look));
                    }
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
        assertEquals("amber", ThemeMode.paletteName(ThemeMode.PALETTE_AMBER));
        assertEquals("teal", ThemeMode.paletteName(ThemeMode.PALETTE_TEAL));
        assertEquals("crimson", ThemeMode.paletteName(ThemeMode.PALETTE_CRIMSON));
        assertEquals("nord", ThemeMode.paletteName(ThemeMode.PALETTE_NORD));
        assertEquals("monochrome", ThemeMode.paletteName(ThemeMode.PALETTE_MONOCHROME));
        assertEquals("custom", ThemeMode.paletteName(ThemeMode.PALETTE_CUSTOM));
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
                ThemeMode.PALETTE_ROSE,
                ThemeMode.PALETTE_AMBER,
                ThemeMode.PALETTE_TEAL,
                ThemeMode.PALETTE_CRIMSON,
                ThemeMode.PALETTE_NORD,
                ThemeMode.PALETTE_MONOCHROME
        };
        for (int palette : palettes) {
            Context screen = buildScreen(palette, false, false);
            backgrounds.add(ThemeMode.color(screen, R.attr.newtubeColorBackground));
            accents.add(ThemeMode.color(screen, R.attr.colorAccent));
            assertEquals(palette, ThemeMode.currentPalette(screen.getTheme()));
        }
        assertEquals("all light backgrounds should be distinct", palettes.length, backgrounds.size());
        assertEquals("all light accents should be distinct", palettes.length, accents.size());
    }

    @Test
    @Config(qualifiers = "night")
    public void curatedDarkPalettesAreDistinctAndKeepAccentsWithPureBlackAndExpressive() {
        int[] curated = {
                ThemeMode.PALETTE_OCEAN,
                ThemeMode.PALETTE_FOREST,
                ThemeMode.PALETTE_SUNSET,
                ThemeMode.PALETTE_LAVENDER,
                ThemeMode.PALETTE_ROSE,
                ThemeMode.PALETTE_AMBER,
                ThemeMode.PALETTE_TEAL,
                ThemeMode.PALETTE_CRIMSON,
                ThemeMode.PALETTE_NORD,
                ThemeMode.PALETTE_MONOCHROME
        };
        Set<Integer> backgrounds = new HashSet<>();
        for (int palette : curated) {
            Context subtle = buildScreen(palette, false, false);
            int darkBg = ThemeMode.color(subtle, R.attr.newtubeColorBackground);
            int darkAccent = ThemeMode.color(subtle, R.attr.colorAccent);
            backgrounds.add(darkBg);
            assertNotEquals(0xFF0F0F0F, darkBg);

            // Subtle mode keeps classic inverse button color
            int subtleBtn = ThemeMode.color(subtle, R.attr.newtubeColorPrimaryButton);
            assertNotEquals(darkAccent, subtleBtn);

            // Expressive mode promotes accent to primary button and progress bar
            Context expressive = buildScreen(palette, false, true);
            assertEquals(darkAccent, ThemeMode.color(expressive, R.attr.newtubeColorPrimaryButton));
            assertEquals(darkAccent, ThemeMode.color(expressive, R.attr.newtubeColorProgress));
            assertTrue(ThemeMode.hasExpressive(expressive.getTheme()));

            // Pure black keeps expressive accents while forcing #000000 bg and #121212 surface
            Context amoled = buildScreen(palette, true, true);
            assertEquals(0xFF000000, ThemeMode.color(amoled, R.attr.newtubeColorBackground));
            assertEquals(0xFF121212, ThemeMode.color(amoled, R.attr.newtubeColorSurface));
            assertEquals("Pure black must preserve palette accent", darkAccent,
                    ThemeMode.color(amoled, R.attr.colorAccent));
            assertEquals("Pure black must preserve expressive button accent", darkAccent,
                    ThemeMode.color(amoled, R.attr.newtubeColorPrimaryButton));
            assertEquals(palette, ThemeMode.currentPalette(amoled.getTheme()));
            assertTrue((ThemeMode.currentLook(amoled) & ThemeMode.LOOK_PURE_BLACK) != 0);
            assertTrue((ThemeMode.currentLook(amoled) & ThemeMode.LOOK_EXPRESSIVE) != 0);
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
            ThemeMode.setExpressive(app, true);
            Context screen = new ContextThemeWrapper(app, R.style.Theme_NewTube);
            ThemeMode.applyPalette(screen);

            assertEquals(0xFF000000, ThemeMode.color(screen, R.attr.newtubeColorBackground));
            assertEquals(0xFFD0BCFF, ThemeMode.color(screen, R.attr.colorAccent));
            assertEquals(0xFFD0BCFF, ThemeMode.color(screen, R.attr.newtubeColorPrimaryButton));
            assertEquals(ThemeMode.PALETTE_LAVENDER, ThemeMode.paletteOf(ThemeMode.currentLook(screen)));

            Context rebuilt = buildScreen(ThemeMode.PALETTE_DEFAULT, false, true);
            assertEquals(0xFF0F0F0F, ThemeMode.color(rebuilt, R.attr.newtubeColorBackground));
            assertEquals(0xFFFFFFFF, ThemeMode.color(rebuilt, R.attr.colorAccent));
            assertEquals(ThemeMode.PALETTE_DEFAULT, ThemeMode.paletteOf(ThemeMode.currentLook(rebuilt)));
            assertEquals("Classic must never enable Expressive overlay", false,
                    ThemeMode.hasExpressive(rebuilt.getTheme()));
        } finally {
            ThemeMode.setExpressive(app, true);
            ThemeMode.setPureBlack(app, false);
            ThemeMode.setPalette(app, ThemeMode.PALETTE_DEFAULT);
        }
    }

    @Test
    public void hexParserAndContrastTextWorkForValidAndInvalidInputs() {
        assertEquals(Integer.valueOf(0xFF7C4DFF), ThemeMode.parseHexColor("#7C4DFF"));
        assertEquals(Integer.valueOf(0xFF7C4DFF), ThemeMode.parseHexColor("7c4dff"));
        assertEquals(Integer.valueOf(0xFFFF00AA), ThemeMode.parseHexColor("#f0a"));
        assertEquals(Integer.valueOf(0xFF00FF88), ThemeMode.parseHexColor(" 0f8 "));
        assertEquals(null, ThemeMode.parseHexColor(""));
        assertEquals(null, ThemeMode.parseHexColor("#12345"));
        assertEquals(null, ThemeMode.parseHexColor("ZZZZZZ"));
        assertEquals("#7C4DFF", ThemeMode.formatHexColor(0xFF7C4DFF));

        assertEquals(0xFF111111, ThemeMode.contrastTextColor(0xFFFFFFFF));
        assertEquals(0xFF111111, ThemeMode.contrastTextColor(0xFFFFEB3B));
        assertEquals(0xFFFFFFFF, ThemeMode.contrastTextColor(0xFF000000));
        assertEquals(0xFFFFFFFF, ThemeMode.contrastTextColor(0xFF0B57D0));
    }

    @Test
    public void customTonalColorDerivesLightDarkPureBlackAndExpressiveVariants() {
        int seed = 0xFF00BFA5;
        int lightBg = ThemeMode.customTonalColor(R.attr.newtubeColorBackground, seed, false, false, true);
        int darkBg = ThemeMode.customTonalColor(R.attr.newtubeColorBackground, seed, true, false, true);
        int amoledBg = ThemeMode.customTonalColor(R.attr.newtubeColorBackground, seed, true, true, true);
        assertNotEquals(lightBg, darkBg);
        assertEquals(0xFF000000, amoledBg);

        int darkAccent = ThemeMode.customTonalColor(R.attr.colorAccent, seed, true, true, true);
        int expressiveBtn = ThemeMode.customTonalColor(R.attr.newtubeColorPrimaryButton, seed, true, true, true);
        int subtleBtn = ThemeMode.customTonalColor(R.attr.newtubeColorPrimaryButton, seed, true, true, false);
        assertEquals(darkAccent, expressiveBtn);
        assertEquals(0xFFF1F1F1, subtleBtn);

        int expressiveProgress = ThemeMode.customTonalColor(R.attr.newtubeColorProgress, seed, false, false, true);
        int subtleProgress = ThemeMode.customTonalColor(R.attr.newtubeColorProgress, seed, false, false, false);
        assertNotEquals(subtleProgress, expressiveProgress);
        assertEquals(0xFFFF0033, subtleProgress);
    }

    private static Context buildScreen(int palette, boolean pureBlack, boolean expressive) {
        Context app = RuntimeEnvironment.getApplication();
        List<Integer> styles = Collections.singletonList(R.style.Theme_NewTube);
        Resources.Theme theme = ThemeMode.buildTheme(app.getResources(), null, styles, pureBlack, palette, expressive);
        return new ContextThemeWrapper(app, 0) {
            @Override
            public Resources.Theme getTheme() {
                return theme;
            }
        };
    }
}
