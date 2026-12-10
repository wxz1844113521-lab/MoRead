package com.mozhi.reader.core.media

import org.junit.Assert.*
import org.junit.Test

class SpriteFramingTest {
    @Test fun tallFigureGetsStageOnlyThighFramingWithoutChangingSourcePixels() {
        val pixels = IntArray(100 * 300) { p ->
            val x = p % 100; val y = p / 100
            if (y in 10..289 && (if (y < 38) x in 42..57 else x in 20..79)) -0x1000000 else 0
        }
        val original = pixels.copyOf()
        assertEquals(SpriteFraming.Frame(20, 10, 60, 162), SpriteFraming.stageFrame(pixels, 100, 300))
        assertArrayEquals(original, pixels)
    }

    @Test fun bustIsOnlyTrimmedAndOpaqueOrEmptySourcesStayWhole() {
        val pixels = IntArray(100 * 100) { p -> if (p % 100 in 10..89 && p / 100 in 10..89) -0x1000000 else 0 }
        assertEquals(SpriteFraming.Frame(10, 10, 80, 80), SpriteFraming.stageFrame(pixels, 100, 100))
        assertEquals(SpriteFraming.Frame(0, 0, 100, 100), SpriteFraming.stageFrame(IntArray(10000) { -1 }, 100, 100))
        assertEquals(SpriteFraming.Frame(0, 0, 100, 100), SpriteFraming.stageFrame(IntArray(10000), 100, 100))
    }
}
