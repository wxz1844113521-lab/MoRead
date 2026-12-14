package com.mozhi.reader.core.media

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PortraitCutoutTest {
    @Test fun openHairlinePreservesFaceWithoutPaintingEmptyCanvas() {
        val source = bitmap(100, 140)
        source.rect(31, 12, 67, 112, Color.DKGRAY)
        source.rect(36, 21, 62, 49, Color.rgb(255, 242, 236))
        source.rect(48, 11, 50, 23, Color.WHITE)
        val result = PortraitCutout.removePlainBackground(source)
        assertTrue(result.applied)
        assertEquals(source.getPixel(49, 30), result.bitmap.getPixel(49, 30))
        assertEquals(0, Color.alpha(result.bitmap.getPixel(49, 8)))
        assertEquals(0, Color.alpha(result.bitmap.getPixel(15, 32)))
    }

    private fun bitmap(width: Int, height: Int, fill: Int = Color.WHITE): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(fill) }

    private fun Bitmap.rect(left: Int, top: Int, right: Int, bottom: Int, color: Int) {
        for (y in top until bottom) for (x in left until right) setPixel(x, y, color)
    }

    @Test
    fun removesWhiteBackgroundAndLeavesTransparentPixels() {
        val source = bitmap(40, 60)
        source.rect(14, 8, 26, 52, Color.BLACK)
        source.rect(18, 16, 22, 28, Color.WHITE)
        val result = PortraitCutout.removePlainBackground(source)
        assertEquals(PortraitCutout.Status.APPLIED, result.status)
        assertNotSame(source, result.bitmap)
        assertEquals(0, Color.alpha(result.bitmap.getPixel(0, 0)))
        assertEquals(255, Color.alpha(result.bitmap.getPixel(20, 20)))
        assertEquals(255, Color.alpha(source.getPixel(0, 0)))
    }

    @Test
    fun alreadyTransparentImageIsLeftUntouched() {
        val source = bitmap(20, 20, Color.TRANSPARENT)
        val result = PortraitCutout.removePlainBackground(source)
        assertEquals(PortraitCutout.Status.ALREADY_TRANSPARENT, result.status)
        assertSame(source, result.bitmap)
    }

    @Test
    fun complexBackgroundFallsBackToOriginal() {
        val source = bitmap(32, 32)
        for (y in 0 until 32) for (x in 0 until 32) {
            source.setPixel(x, y, Color.rgb((x * 7) and 0xFF, (y * 11) and 0xFF, (x * y) and 0xFF))
        }
        val result = PortraitCutout.removePlainBackground(source)
        assertEquals(PortraitCutout.Status.REJECTED, result.status)
        assertEquals(PortraitCutout.RejectReason.COMPLEX_BACKGROUND, result.rejectReason)
        assertSame(source, result.bitmap)
    }

    @Test
    fun nearWhiteCanvasIsClearedWithoutErodingDarkOutline() {
        val source = bitmap(36, 48, Color.rgb(247, 247, 245))
        source.rect(10, 4, 26, 44, Color.BLACK)
        source.rect(14, 12, 22, 32, Color.WHITE)
        val result = PortraitCutout.removePlainBackground(source)
        assertEquals(PortraitCutout.Status.APPLIED, result.status)
        assertEquals(255, Color.alpha(result.bitmap.getPixel(10, 20)))
        assertEquals(255, Color.alpha(result.bitmap.getPixel(18, 20)))
        assertTrue(Color.alpha(result.bitmap.getPixel(0, 0)) < 16)
    }

    @Test
    fun whiteDressInteriorAndOpaqueWhiteGapAreNotMistakenForCanvas() {
        val source = bitmap(64, 96)
        source.rect(16, 8, 48, 88, Color.BLACK)
        source.rect(20, 28, 44, 76, Color.WHITE)
        source.rect(22, 22, 42, 27, Color.WHITE)

        val result = PortraitCutout.removePlainBackground(source)

        assertEquals(PortraitCutout.Status.APPLIED, result.status)
        assertEquals(0, Color.alpha(result.bitmap.getPixel(0, 0)))
        assertEquals(255, Color.alpha(result.bitmap.getPixel(32, 50)))
        assertEquals(255, Color.alpha(result.bitmap.getPixel(32, 24)))
    }

    @Test
    fun smallBackgroundPocketBesideOutlineIsClearedButSeparatedWeaponIsKept() {
        val source = bitmap(72, 80)
        source.rect(14, 10, 38, 66, Color.BLACK)
        // A small canvas-colored pocket near the cleared edge but enclosed by the bent arm.
        source.rect(8, 20, 15, 32, Color.WHITE)
        // A detached weapon is substantial enough to remain part of the character.
        source.rect(48, 28, 57, 52, Color.BLACK)

        val result = PortraitCutout.removePlainBackground(source)

        assertEquals(PortraitCutout.Status.APPLIED, result.status)
        assertTrue(Color.alpha(result.bitmap.getPixel(11, 25)) < 16)
        assertEquals(255, Color.alpha(result.bitmap.getPixel(52, 38)))
    }

    @Test
    fun isolatedNoiseSpecksAreRemoved() {
        val source = bitmap(64, 80)
        source.rect(12, 8, 38, 70, Color.BLACK)
        source.setPixel(52, 20, Color.BLACK)
        source.setPixel(56, 48, Color.BLACK)

        val result = PortraitCutout.removePlainBackground(source)

        assertEquals(PortraitCutout.Status.APPLIED, result.status)
        assertEquals(255, Color.alpha(result.bitmap.getPixel(20, 30)))
        assertEquals(0, Color.alpha(result.bitmap.getPixel(52, 20)))
        assertEquals(0, Color.alpha(result.bitmap.getPixel(56, 48)))
    }

    @Test
    fun tinyOrBlankImageUsesSafeFallback() {
        val tiny = bitmap(2, 2)
        val tinyResult = PortraitCutout.removePlainBackground(tiny)
        assertSame(tiny, tinyResult.bitmap)
        assertEquals(PortraitCutout.RejectReason.INVALID_IMAGE, tinyResult.rejectReason)

        val blank = bitmap(32, 32)
        val blankResult = PortraitCutout.removePlainBackground(blank)
        assertEquals(PortraitCutout.Status.REJECTED, blankResult.status)
        assertEquals(PortraitCutout.RejectReason.FAINT, blankResult.rejectReason)
        assertSame(blank, blankResult.bitmap)
    }
}
