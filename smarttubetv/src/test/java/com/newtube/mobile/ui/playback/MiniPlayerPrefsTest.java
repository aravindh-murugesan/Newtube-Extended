package com.newtube.mobile.ui.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MiniPlayerPrefsTest {

    @Test
    public void normalizeStyle_defaultsToCompactForUnknownOrNull() {
        assertEquals(MiniPlayerPrefs.STYLE_COMPACT, MiniPlayerPrefs.normalizeStyle(null));
        assertEquals(MiniPlayerPrefs.STYLE_COMPACT, MiniPlayerPrefs.normalizeStyle("bogus"));
        assertEquals(MiniPlayerPrefs.STYLE_COMPACT, MiniPlayerPrefs.normalizeStyle(MiniPlayerPrefs.STYLE_COMPACT));
        assertEquals(MiniPlayerPrefs.STYLE_CONTROLS, MiniPlayerPrefs.normalizeStyle(MiniPlayerPrefs.STYLE_CONTROLS));
        assertEquals(MiniPlayerPrefs.STYLE_BAR, MiniPlayerPrefs.normalizeStyle(MiniPlayerPrefs.STYLE_BAR));
    }

    @Test
    public void normalizePosition_defaultsToBottomEndForUnknownOrNull() {
        assertEquals(MiniPlayerPrefs.POS_BOTTOM_END, MiniPlayerPrefs.normalizePosition(null));
        assertEquals(MiniPlayerPrefs.POS_BOTTOM_END, MiniPlayerPrefs.normalizePosition("middle"));
        assertEquals(MiniPlayerPrefs.POS_BOTTOM_START, MiniPlayerPrefs.normalizePosition(MiniPlayerPrefs.POS_BOTTOM_START));
        assertEquals(MiniPlayerPrefs.POS_TOP_END, MiniPlayerPrefs.normalizePosition(MiniPlayerPrefs.POS_TOP_END));
        assertEquals(MiniPlayerPrefs.POS_TOP_START, MiniPlayerPrefs.normalizePosition(MiniPlayerPrefs.POS_TOP_START));
    }

    @Test
    public void edgePredicates_matchCornerNames() {
        assertTrue(MiniPlayerPrefs.isTop(MiniPlayerPrefs.POS_TOP_START));
        assertTrue(MiniPlayerPrefs.isTop(MiniPlayerPrefs.POS_TOP_END));
        assertFalse(MiniPlayerPrefs.isTop(MiniPlayerPrefs.POS_BOTTOM_START));
        assertFalse(MiniPlayerPrefs.isTop(MiniPlayerPrefs.POS_BOTTOM_END));

        assertTrue(MiniPlayerPrefs.isStart(MiniPlayerPrefs.POS_TOP_START));
        assertTrue(MiniPlayerPrefs.isStart(MiniPlayerPrefs.POS_BOTTOM_START));
        assertFalse(MiniPlayerPrefs.isStart(MiniPlayerPrefs.POS_TOP_END));
        assertFalse(MiniPlayerPrefs.isStart(MiniPlayerPrefs.POS_BOTTOM_END));
    }

    @Test
    public void clampWidthDp_respectsMinMaxAndContainerLimit() {
        assertEquals(MiniPlayerPrefs.MIN_WIDTH_DP, MiniPlayerPrefs.clampWidthDp(100, 360));
        assertEquals(MiniPlayerPrefs.MAX_WIDTH_DP, MiniPlayerPrefs.clampWidthDp(400, 500));
        assertEquals(280, MiniPlayerPrefs.clampWidthDp(310, 280));
        assertEquals(220, MiniPlayerPrefs.clampWidthDp(220, 360));
        assertEquals(MiniPlayerPrefs.MIN_WIDTH_DP, MiniPlayerPrefs.clampWidthDp(120, 100));
    }

    @Test
    public void cardHeightDp_preservesLegacySmallAndUses16By9Otherwise() {
        assertEquals(102, MiniPlayerPrefs.cardHeightDp(MiniPlayerPrefs.WIDTH_SMALL_DP));
        assertEquals(124, MiniPlayerPrefs.cardHeightDp(MiniPlayerPrefs.WIDTH_MEDIUM_DP));
        assertEquals(146, MiniPlayerPrefs.cardHeightDp(MiniPlayerPrefs.WIDTH_LARGE_DP));
    }

    @Test
    public void nearestCorner_snapsToExpectedQuadrant() {
        assertEquals(MiniPlayerPrefs.POS_TOP_START, MiniPlayerPrefs.nearestCorner(100, 100, 1000, 2000));
        assertEquals(MiniPlayerPrefs.POS_TOP_END, MiniPlayerPrefs.nearestCorner(900, 100, 1000, 2000));
        assertEquals(MiniPlayerPrefs.POS_BOTTOM_START, MiniPlayerPrefs.nearestCorner(100, 1800, 1000, 2000));
        assertEquals(MiniPlayerPrefs.POS_BOTTOM_END, MiniPlayerPrefs.nearestCorner(900, 1800, 1000, 2000));
    }

    @Test
    public void flipVerticalForBar_preservesHorizontalPreference() {
        assertEquals(MiniPlayerPrefs.POS_TOP_START,
                MiniPlayerPrefs.flipVerticalForBar(MiniPlayerPrefs.POS_BOTTOM_START, 200, 2000));
        assertEquals(MiniPlayerPrefs.POS_TOP_END,
                MiniPlayerPrefs.flipVerticalForBar(MiniPlayerPrefs.POS_BOTTOM_END, 200, 2000));
        assertEquals(MiniPlayerPrefs.POS_BOTTOM_START,
                MiniPlayerPrefs.flipVerticalForBar(MiniPlayerPrefs.POS_TOP_START, 1800, 2000));
        assertEquals(MiniPlayerPrefs.POS_BOTTOM_END,
                MiniPlayerPrefs.flipVerticalForBar(MiniPlayerPrefs.POS_TOP_END, 1800, 2000));
    }

    @Test
    public void seekTargetMs_clampsAtZeroAndDuration() {
        assertEquals(0L, MiniPlayerPrefs.seekTargetMs(4_000L, 120_000L, -10_000L));
        assertEquals(25_000L, MiniPlayerPrefs.seekTargetMs(35_000L, 120_000L, -10_000L));
        assertEquals(120_000L, MiniPlayerPrefs.seekTargetMs(115_000L, 120_000L, 10_000L));
        assertEquals(45_000L, MiniPlayerPrefs.seekTargetMs(35_000L, 120_000L, 10_000L));
        assertEquals(20_000L, MiniPlayerPrefs.seekTargetMs(10_000L, 0L, 10_000L));
        assertEquals(0L, MiniPlayerPrefs.seekTargetMs(2_000L, -1L, -10_000L));
    }

    @Test
    public void sizePresetFor_distinguishesPresetsFromCustomPinch() {
        assertEquals(MiniPlayerPrefs.SIZE_SMALL, MiniPlayerPrefs.sizePresetFor(MiniPlayerPrefs.WIDTH_SMALL_DP));
        assertEquals(MiniPlayerPrefs.SIZE_MEDIUM, MiniPlayerPrefs.sizePresetFor(MiniPlayerPrefs.WIDTH_MEDIUM_DP));
        assertEquals(MiniPlayerPrefs.SIZE_LARGE, MiniPlayerPrefs.sizePresetFor(MiniPlayerPrefs.WIDTH_LARGE_DP));
        assertEquals(MiniPlayerPrefs.SIZE_CUSTOM, MiniPlayerPrefs.sizePresetFor(205));
    }

    @Test
    public void shouldShowPipSeekActions_requiresSeekStyleAndThreeSlots() {
        assertFalse(MiniPlayerPrefs.shouldShowPipSeekActions(MiniPlayerPrefs.STYLE_COMPACT, 3));
        assertTrue(MiniPlayerPrefs.shouldShowPipSeekActions(MiniPlayerPrefs.STYLE_CONTROLS, 3));
        assertTrue(MiniPlayerPrefs.shouldShowPipSeekActions(MiniPlayerPrefs.STYLE_BAR, 3));
        assertTrue(MiniPlayerPrefs.shouldShowPipSeekActions(MiniPlayerPrefs.STYLE_CONTROLS, 5));
        assertFalse(MiniPlayerPrefs.shouldShowPipSeekActions(MiniPlayerPrefs.STYLE_CONTROLS, 2));
        assertFalse(MiniPlayerPrefs.shouldShowPipSeekActions(MiniPlayerPrefs.STYLE_BAR, 1));
    }

    @Test
    public void shouldRevealCloseOption_requiresMeaningfulPullOrFling() {
        assertFalse(MiniPlayerPrefs.shouldRevealCloseOption(0f, 0f));
        assertFalse(MiniPlayerPrefs.shouldRevealCloseOption(12f, 500f));
        assertFalse(MiniPlayerPrefs.shouldRevealCloseOption(28f, 100f));
        assertTrue(MiniPlayerPrefs.shouldRevealCloseOption(MiniPlayerPrefs.SWIPE_DOWN_REVEAL_DP, 0f));
        assertTrue(MiniPlayerPrefs.shouldRevealCloseOption(65f, -50f));
        assertTrue(MiniPlayerPrefs.shouldRevealCloseOption(20f, MiniPlayerPrefs.SWIPE_DOWN_FLING_DP_PER_SEC));
    }

    @Test
    public void shouldEnterPipFromMiniOnLeave_checksAllGuards() {
        assertTrue(MiniPlayerBridge.shouldEnterPipFromMiniOnLeave(
                true, true, false, true, false, false, false, true, true));
        assertFalse(MiniPlayerBridge.shouldEnterPipFromMiniOnLeave(
                false, true, false, true, false, false, false, true, true));
        assertFalse(MiniPlayerBridge.shouldEnterPipFromMiniOnLeave(
                true, false, false, true, false, false, false, true, true));
        assertFalse(MiniPlayerBridge.shouldEnterPipFromMiniOnLeave(
                true, true, true, true, false, false, false, true, true));
        assertFalse(MiniPlayerBridge.shouldEnterPipFromMiniOnLeave(
                true, true, false, false, false, false, false, true, true));
        assertFalse(MiniPlayerBridge.shouldEnterPipFromMiniOnLeave(
                true, true, false, true, true, false, false, true, true));
        assertFalse(MiniPlayerBridge.shouldEnterPipFromMiniOnLeave(
                true, true, false, true, false, true, false, true, true));
        assertFalse(MiniPlayerBridge.shouldEnterPipFromMiniOnLeave(
                true, true, false, true, false, false, true, true, true));
        assertFalse(MiniPlayerBridge.shouldEnterPipFromMiniOnLeave(
                true, true, false, true, false, false, false, false, true));
        assertFalse(MiniPlayerBridge.shouldEnterPipFromMiniOnLeave(
                true, true, false, true, false, false, false, true, false));
    }

    @Test
    public void shouldAutoEnterHostPip_checksAllGuards() {
        // Happy path: all guards pass
        assertTrue(MobileMiniPlayerController.shouldAutoEnterHostPip(
                true, true, false, false, false, false, true, true, false, false, false, true, true));
        // SDK < 31
        assertFalse(MobileMiniPlayerController.shouldAutoEnterHostPip(
                false, true, false, false, false, false, true, true, false, false, false, true, true));
        // Mini inactive
        assertFalse(MobileMiniPlayerController.shouldAutoEnterHostPip(
                true, false, false, false, false, false, true, true, false, false, false, true, true));
        // Closing
        assertFalse(MobileMiniPlayerController.shouldAutoEnterHostPip(
                true, true, true, false, false, false, true, true, false, false, false, true, true));
        // Already in PiP
        assertFalse(MobileMiniPlayerController.shouldAutoEnterHostPip(
                true, true, false, true, false, false, true, true, false, false, false, true, true));
        // PiP enter pending
        assertFalse(MobileMiniPlayerController.shouldAutoEnterHostPip(
                true, true, false, false, true, false, true, true, false, false, false, true, true));
        // Host stopped
        assertFalse(MobileMiniPlayerController.shouldAutoEnterHostPip(
                true, true, false, false, false, true, true, true, false, false, false, true, true));
        // Bar hidden
        assertFalse(MobileMiniPlayerController.shouldAutoEnterHostPip(
                true, true, false, false, false, false, false, true, false, false, false, true, true));
        // PiP unsupported
        assertFalse(MobileMiniPlayerController.shouldAutoEnterHostPip(
                true, true, false, false, false, false, true, false, false, false, false, true, true));
        // Host finishing
        assertFalse(MobileMiniPlayerController.shouldAutoEnterHostPip(
                true, true, false, false, false, false, true, true, true, false, false, true, true));
        // New view pending
        assertFalse(MobileMiniPlayerController.shouldAutoEnterHostPip(
                true, true, false, false, false, false, true, true, false, true, false, true, true));
        // Recent internal launch
        assertFalse(MobileMiniPlayerController.shouldAutoEnterHostPip(
                true, true, false, false, false, false, true, true, false, false, true, true, true));
        // Paused / ended
        assertFalse(MobileMiniPlayerController.shouldAutoEnterHostPip(
                true, true, false, false, false, false, true, true, false, false, false, false, true));
        // Audio-only background mode
        assertFalse(MobileMiniPlayerController.shouldAutoEnterHostPip(
                true, true, false, false, false, false, true, true, false, false, false, true, false));
    }

    @Test
    public void hostPipPauseAndDismissHelpers_workAsExpected() {
        assertTrue(MobileMiniPlayerController.shouldKeepTextureOnHostPause(true, false));
        assertTrue(MobileMiniPlayerController.shouldKeepTextureOnHostPause(false, true));
        assertTrue(MobileMiniPlayerController.shouldKeepTextureOnHostPause(true, true));
        assertFalse(MobileMiniPlayerController.shouldKeepTextureOnHostPause(false, false));

        assertTrue(MobileMiniPlayerController.shouldDismissOnPipExit(true));
        assertFalse(MobileMiniPlayerController.shouldDismissOnPipExit(false));
    }

    @Test
    public void fitAspect_centersLargestRectOfPipRatioInsideCard() {
        // A 16:9 video in a slightly taller card: full width, centered vertically.
        org.junit.Assert.assertArrayEquals(new int[] {100, 212, 420, 392},
                MobileMiniPlayerController.fitAspect(100, 200, 420, 404, 16f / 9f));
        // A vertical video in a 16:9 card: full height, centered horizontally.
        org.junit.Assert.assertArrayEquals(new int[] {109, 0, 210, 180},
                MobileMiniPlayerController.fitAspect(0, 0, 320, 180, 9f / 16f));
    }

    @Test
    public void fitAspect_rejectsEmptyBoundsAndBadRatios() {
        org.junit.Assert.assertNull(MobileMiniPlayerController.fitAspect(0, 0, 0, 100, 1.5f));
        org.junit.Assert.assertNull(MobileMiniPlayerController.fitAspect(0, 0, 100, 100, 0f));
        org.junit.Assert.assertNull(MobileMiniPlayerController.fitAspect(0, 0, 100, 100, Float.NaN));
        org.junit.Assert.assertNull(MobileMiniPlayerController.fitAspect(0, 0, 100, 100,
                Float.POSITIVE_INFINITY));
    }
}
