package com.mozhi.reader.core.media

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Region fixtures adapted from CicaTavern cutout.test.mjs (AGPL-3.0). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PortraitCutoutDetailTest {
    private val white = Color.rgb(252, 251, 253)
    private val robe = Color.rgb(40, 43, 47)
    private val grey = Color.rgb(205, 205, 210)
    private val skin = Color.rgb(238, 205, 186)

    private fun picture(width: Int, height: Int, paint: (Int, Int) -> Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            for (y in 0 until height) for (x in 0 until width) setPixel(x, y, paint(x, y))
        }

    @Test fun stockingsAtBottomStayWhileBackgroundBetweenLegsClears() {
        val source = picture(80, 100) { x, y ->
            when {
                y < 15 -> white
                y < 55 -> if (kotlin.math.abs(x - 40) <= 30) robe else white
                else -> {
                    val centre = listOf(22, 58).firstOrNull { kotlin.math.abs(x - it) <= 14 }
                    when {
                        centre == null -> white
                        kotlin.math.abs(x - centre) == 14 -> robe
                        kotlin.math.abs(x - centre) <= 3 && y >= 65 -> white
                        else -> grey
                    }
                }
            }
        }
        val result = PortraitCutout.removePlainBackground(source)
        assertEquals(PortraitCutout.Status.APPLIED, result.status)
        assertEquals(0, Color.alpha(result.bitmap.getPixel(40, 90)))
        assertEquals(255, Color.alpha(result.bitmap.getPixel(22, 90)))
        assertEquals(255, Color.alpha(result.bitmap.getPixel(58, 99)))
        assertEquals(255, Color.alpha(source.getPixel(40, 90)))
    }

    @Test fun painterlyBareLegGapClearsWithoutRemovingSkin() {
        val source = picture(80, 100) { x, y ->
            if (y < 15) white else if (y < 55) {
                if (kotlin.math.abs(x - 40) <= 30) robe else white
            } else if (listOf(22, 58).any { kotlin.math.abs(x - it) <= 12 }) skin else white
        }
        val result = PortraitCutout.removePlainBackground(source)
        assertEquals(PortraitCutout.Status.APPLIED, result.status)
        assertEquals(0, Color.alpha(result.bitmap.getPixel(40, 90)))
        assertEquals(255, Color.alpha(result.bitmap.getPixel(22, 95)))
    }

    @Test fun blackPaddingCannotJoinWhiteStockingsToBackground() {
        val source = picture(80, 108) { x, row ->
            val y = row - 4
            when {
                row < 4 || row >= 104 -> Color.BLACK
                y < 15 -> white
                y < 55 -> if (kotlin.math.abs(x - 40) <= 30) robe else white
                else -> {
                    val centre = listOf(22, 58).firstOrNull { kotlin.math.abs(x - it) <= 14 }
                    when {
                        centre == null -> white
                        kotlin.math.abs(x - centre) == 14 -> robe
                        kotlin.math.abs(x - centre) <= 3 && y >= 65 -> white
                        else -> grey
                    }
                }
            }
        }
        val result = PortraitCutout.removePlainBackground(source)
        assertEquals(PortraitCutout.Status.APPLIED, result.status)
        assertEquals(255, Color.alpha(result.bitmap.getPixel(22, 94)))
        assertEquals(255, Color.alpha(result.bitmap.getPixel(58, 103)))
        assertEquals(0, Color.alpha(result.bitmap.getPixel(40, 94)))
        assertEquals(0, Color.alpha(result.bitmap.getPixel(58, 104)))
    }

    @Test fun upperBackgroundSplitByPaleHeadgearStillClears() {
        val source = picture(80, 80) { x, y ->
            if (x in 52..60 && y < 40) grey
            else if (y >= 40 && kotlin.math.abs(x - 50) <= 18) robe else white
        }
        val result = PortraitCutout.removePlainBackground(source)
        assertEquals(PortraitCutout.Status.APPLIED, result.status)
        assertEquals(0, Color.alpha(result.bitmap.getPixel(70, 5)))
        assertEquals(255, Color.alpha(result.bitmap.getPixel(56, 5)))
    }

    @Test fun pairedBlackPaddingClearsWithBackgroundAndSingleDarkRobeEdgeStays() {
        val padded = picture(60, 80) { x, y ->
            if (y < 4 || y > 75) Color.BLACK
            else if (kotlin.math.abs(x - 30) < 10 && y > 20) robe else white
        }
        val result = PortraitCutout.removePlainBackground(padded)
        assertEquals(PortraitCutout.Status.APPLIED, result.status)
        assertEquals(0, Color.alpha(result.bitmap.getPixel(30, 1)))
        assertEquals(0, Color.alpha(result.bitmap.getPixel(5, 40)))
        val robeAtBottom = picture(60, 80) { x, y ->
            if (y < 20 || y < 40 && kotlin.math.abs(x - 30) > 10) white else robe
        }
        val kept = PortraitCutout.removePlainBackground(robeAtBottom)
        assertEquals(PortraitCutout.Status.APPLIED, kept.status)
        assertEquals(255, Color.alpha(kept.bitmap.getPixel(0, 79)))
    }

    @Test fun enclosedWhiteHighlightNearOutlineStays() {
        val source = picture(60, 80) { x, y ->
            if (x in 15..44 && y in 10..74) {
                if (x in 17..18 && y in 30..34) white else robe
            } else white
        }
        val result = PortraitCutout.removePlainBackground(source)
        assertEquals(PortraitCutout.Status.APPLIED, result.status)
        assertEquals(255, Color.alpha(result.bitmap.getPixel(17, 32)))
    }

    @Test fun matteBlendIsUnmixedInsteadOfLeavingOpaqueWhiteHalo() {
        val source = picture(60, 80) { x, y ->
            if (y in 12..69 && x in 20..39) Color.BLACK
            else if (y in 12..69 && x == 19) Color.rgb(220, 220, 220) else Color.WHITE
        }
        val result = PortraitCutout.removePlainBackground(source)
        assertEquals(PortraitCutout.Status.APPLIED, result.status)
        val edge = result.bitmap.getPixel(19, 40)
        assertTrue("white matte removed from edge RGB", Color.red(edge) < 40)
        assertTrue("coverage follows blend", Color.alpha(edge) in 24..48)
        assertEquals(Color.BLACK, result.bitmap.getPixel(20, 40))
    }

    @Test fun longDetachedFineAccessoryIsNotMistakenForAnAreaBasedSpeck() {
        val source = picture(200, 300) { x, y ->
            if (x in 50..149 && y in 30..279 || x == 160 && y in 50..199) Color.BLACK else Color.WHITE
        }
        val result = PortraitCutout.removePlainBackground(source)
        assertEquals(PortraitCutout.Status.APPLIED, result.status)
        assertEquals(255, Color.alpha(result.bitmap.getPixel(160, 100)))
        assertEquals(0, Color.alpha(result.bitmap.getPixel(159, 100)))
    }
}
