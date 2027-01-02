package com.mozhi.reader.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowLayoutTest {
    @Test
    fun windowClassUsesAvailableWidthBoundaries() {
        assertEquals(MoReadWindowWidth.COMPACT, MoReadLayoutPolicy.windowWidth(0f))
        assertEquals(MoReadWindowWidth.COMPACT, MoReadLayoutPolicy.windowWidth(599.9f))
        assertEquals(MoReadWindowWidth.MEDIUM, MoReadLayoutPolicy.windowWidth(600f))
        assertEquals(MoReadWindowWidth.MEDIUM, MoReadLayoutPolicy.windowWidth(839.9f))
        assertEquals(MoReadWindowWidth.EXPANDED, MoReadLayoutPolicy.windowWidth(840f))
        assertEquals(MoReadWindowWidth.EXPANDED, MoReadLayoutPolicy.windowWidth(1280f))
    }

    @Test
    fun onlyCompactKeepsBottomDockSpace() {
        assertEquals(124f, MoReadLayoutPolicy.rootBottomPaddingDp(MoReadWindowWidth.COMPACT))
        assertEquals(32f, MoReadLayoutPolicy.rootBottomPaddingDp(MoReadWindowWidth.MEDIUM))
        assertEquals(32f, MoReadLayoutPolicy.rootBottomPaddingDp(MoReadWindowWidth.EXPANDED))
    }

    @Test
    fun sidePaneRequiresExpandedWindow() {
        assertFalse(MoReadLayoutPolicy.allowsCompanionPane(839.9f))
        assertTrue(MoReadLayoutPolicy.allowsCompanionPane(840f))
    }

    @Test
    fun dualPageRequiresBothWindowAndRemainingReaderWidth() {
        assertFalse(MoReadLayoutPolicy.allowsDualPage(839f, 800f))
        assertFalse(MoReadLayoutPolicy.allowsDualPage(840f, 719.9f))
        assertTrue(MoReadLayoutPolicy.allowsDualPage(840f, 720f))
        val companion = MoReadLayoutPolicy.CompanionPaneWidthDp
        assertTrue(MoReadLayoutPolicy.allowsDualPage(1280f, 1280f - companion))
        assertFalse(MoReadLayoutPolicy.allowsDualPage(1024f, 1024f - companion))
    }

    @Test
    fun fiveTierWindowSizeClassFollowsMaterial3Boundaries() {
        assertEquals(MoReadWindowSizeTier.COMPACT, MoReadLayoutPolicy.windowSizeTier(0f))
        assertEquals(MoReadWindowSizeTier.COMPACT, MoReadLayoutPolicy.windowSizeTier(599.9f))
        assertEquals(MoReadWindowSizeTier.MEDIUM, MoReadLayoutPolicy.windowSizeTier(600f))
        assertEquals(MoReadWindowSizeTier.MEDIUM, MoReadLayoutPolicy.windowSizeTier(839.9f))
        assertEquals(MoReadWindowSizeTier.EXPANDED, MoReadLayoutPolicy.windowSizeTier(840f))
        assertEquals(MoReadWindowSizeTier.EXPANDED, MoReadLayoutPolicy.windowSizeTier(1199.9f))
        assertEquals(MoReadWindowSizeTier.LARGE, MoReadLayoutPolicy.windowSizeTier(1200f))
        assertEquals(MoReadWindowSizeTier.LARGE, MoReadLayoutPolicy.windowSizeTier(1599.9f))
        assertEquals(MoReadWindowSizeTier.EXTRA_LARGE, MoReadLayoutPolicy.windowSizeTier(1600f))
    }

    @Test
    fun responsivePaddingGutterAndGalleryColumnsScaleMonotonically() {
        assertEquals(20f, MoReadLayoutPolicy.contentHorizontalPaddingDp(MoReadWindowSizeTier.COMPACT))
        assertEquals(24f, MoReadLayoutPolicy.contentHorizontalPaddingDp(MoReadWindowSizeTier.MEDIUM))
        assertEquals(32f, MoReadLayoutPolicy.contentHorizontalPaddingDp(MoReadWindowSizeTier.EXPANDED))
        assertEquals(40f, MoReadLayoutPolicy.contentHorizontalPaddingDp(MoReadWindowSizeTier.LARGE))
        assertEquals(48f, MoReadLayoutPolicy.contentHorizontalPaddingDp(MoReadWindowSizeTier.EXTRA_LARGE))

        assertEquals(12f, MoReadLayoutPolicy.gridGutterDp(MoReadWindowSizeTier.COMPACT))
        assertEquals(16f, MoReadLayoutPolicy.gridGutterDp(MoReadWindowSizeTier.MEDIUM))
        assertEquals(24f, MoReadLayoutPolicy.gridGutterDp(MoReadWindowSizeTier.EXPANDED))
        assertEquals(32f, MoReadLayoutPolicy.gridGutterDp(MoReadWindowSizeTier.LARGE))
        assertEquals(32f, MoReadLayoutPolicy.gridGutterDp(MoReadWindowSizeTier.EXTRA_LARGE))

        assertEquals(2, MoReadLayoutPolicy.galleryColumnCount(MoReadWindowSizeTier.COMPACT))
        assertEquals(3, MoReadLayoutPolicy.galleryColumnCount(MoReadWindowSizeTier.MEDIUM))
        assertEquals(4, MoReadLayoutPolicy.galleryColumnCount(MoReadWindowSizeTier.EXPANDED))
        assertEquals(5, MoReadLayoutPolicy.galleryColumnCount(MoReadWindowSizeTier.LARGE))
        assertEquals(6, MoReadLayoutPolicy.galleryColumnCount(MoReadWindowSizeTier.EXTRA_LARGE))
    }

    @Test
    fun tabletSettingsIncludesImageGenDestination() {
        assertEquals(SettingsDestination.IMAGE_GEN, settingsDestination("image-gen-settings"))
        assertTrue(SettingsDestination.entries.contains(SettingsDestination.IMAGE_GEN))
    }
}
