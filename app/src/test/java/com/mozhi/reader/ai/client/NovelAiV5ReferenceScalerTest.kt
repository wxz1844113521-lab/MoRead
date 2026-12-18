package com.mozhi.reader.ai.client

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelAiV5ReferenceScalerTest {
    private val white = 0xFFFFFFFF.toInt()
    private val ink = 0xFF204060.toInt()

    @Test
    fun portraitBucketTableHas49EntriesAndBothOrientations() {
        val portrait = NovelAiV5ReferenceScaler.PORTRAIT_BUCKETS
        assertEquals(49, portrait.size)
        for (height in 1024..4096 step 64) {
            val expectedWidth = ((1_048_576 / height) / 64) * 64
            val bucket = portrait[(height - 1024) / 64]
            assertEquals(expectedWidth to height, bucket)
            assertTrue(bucket.first > 0 && bucket.first % 64 == 0)
        }
        assertEquals(1024 to 1024, portrait.first())
        assertEquals(256 to 4096, portrait.last())
        val all = NovelAiV5ReferenceScaler.V5_BUCKETS
        assertEquals(97, all.size)
        assertTrue((832 to 1216) in all)
        assertTrue((1216 to 832) in all)
        portrait.forEach { (width, height) ->
            assertTrue((width to height) in all)
            assertTrue((height to width) in all)
        }
    }

    @Test
    fun pickV5BucketChoosesClosestLogAspectRatio() {
        assertEquals(832 to 1216, NovelAiV5ReferenceScaler.pickV5Bucket(832, 1216))
        assertEquals(1216 to 832, NovelAiV5ReferenceScaler.pickV5Bucket(1216, 832))
        assertEquals(1024 to 1024, NovelAiV5ReferenceScaler.pickV5Bucket(1024, 1024))
        assertEquals(1024 to 1024, NovelAiV5ReferenceScaler.pickV5Bucket(0, 0))
        val wide = NovelAiV5ReferenceScaler.pickV5Bucket(1600, 900)
        val tall = NovelAiV5ReferenceScaler.pickV5Bucket(900, 1600)
        assertTrue(wide.first > wide.second)
        assertTrue(tall.first < tall.second)
        assertEquals(wide, tall.second to tall.first)
        val odd = NovelAiV5ReferenceScaler.pickV5Bucket(1000, 1500)
        assertTrue(odd.first < odd.second)
    }

    @Test
    fun mapV5StrengthMapsZeroToOneToRangeOneToFive() {
        assertEquals(1f, NovelAiV5ReferenceScaler.mapV5Strength(0f), 0.0001f)
        assertEquals(5f, NovelAiV5ReferenceScaler.mapV5Strength(1f), 0.0001f)
        assertEquals(3f, NovelAiV5ReferenceScaler.mapV5Strength(0.5f), 0.0001f)
        assertEquals(2.32f, NovelAiV5ReferenceScaler.mapV5Strength(0.33f), 0.0001f)
        assertEquals(2.33f, NovelAiV5ReferenceScaler.mapV5Strength(0.333f), 0.0001f)
        assertEquals(5f, NovelAiV5ReferenceScaler.mapV5Strength(2f), 0.0001f)
        assertEquals(1f, NovelAiV5ReferenceScaler.mapV5Strength(-1f), 0.0001f)
        assertEquals(1f, NovelAiV5ReferenceScaler.mapV5Strength(Float.NaN), 0.0001f)
    }

    @Test
    fun v5ReferenceCaptionMapsCharacterAndStyleToAnyOutfit() {
        assertEquals("character&style_anyoutfit", NovelAiV5ReferenceScaler.v5ReferenceCaption("character&style"))
        assertEquals("character&style_anyoutfit", NovelAiV5ReferenceScaler.v5ReferenceCaption("CHARACTER&STYLE"))
        assertEquals("character&style_anyoutfit", NovelAiV5ReferenceScaler.v5ReferenceCaption("character&style_anyoutfit"))
        assertEquals("character", NovelAiV5ReferenceScaler.v5ReferenceCaption("character"))
        assertEquals("style", NovelAiV5ReferenceScaler.v5ReferenceCaption("style"))
        assertEquals("character", NovelAiV5ReferenceScaler.v5ReferenceCaption(""))
    }

    @Test
    fun detectWhiteBorderCropStripsUniformWhiteBorder() {
        val width = 5
        val height = 5
        val pixels = IntArray(width * height) { index ->
            val x = index % width
            val y = index / width
            if (x == 0 || y == 0 || x == width - 1 || y == height - 1) white else ink
        }

        val crop = NovelAiV5ReferenceScaler.detectWhiteBorderCrop(pixels, width, height)

        assertEquals(1, crop.left)
        assertEquals(1, crop.top)
        assertEquals(4, crop.right)
        assertEquals(4, crop.bottom)
        assertEquals(3, crop.width)
        assertEquals(3, crop.height)
    }

    @Test
    fun detectWhiteBorderCropTreatsTransparentAndNearWhiteAsBorder() {
        val transparent = 0x00000000
        val nearWhite = 0xFFFAFAFA.toInt()
        val width = 4
        val height = 4
        val pixels = IntArray(width * height) { index ->
            val x = index % width
            val y = index / width
            when {
                x == 0 || y == 0 -> transparent
                x == width - 1 -> nearWhite
                y == height - 1 -> nearWhite
                else -> ink
            }
        }
        val crop = NovelAiV5ReferenceScaler.detectWhiteBorderCrop(pixels, width, height)
        assertEquals(1, crop.left)
        assertEquals(1, crop.top)
        assertEquals(3, crop.right)
        assertEquals(3, crop.bottom)

        val allWhite = IntArray(9) { white }
        val full = NovelAiV5ReferenceScaler.detectWhiteBorderCrop(allWhite, 3, 3)
        assertEquals(0, full.left)
        assertEquals(0, full.top)
        assertEquals(3, full.right)
        assertEquals(3, full.bottom)
        val invalid = NovelAiV5ReferenceScaler.detectWhiteBorderCrop(IntArray(0), 2, 2)
        assertEquals(0, invalid.left)
        assertEquals(2, invalid.right)
    }

    @Test
    fun scaleForV5FallsBackToOriginalBytesWhenDecodeFails() {
        val original = byteArrayOf(1, 2, 3, 4, 5)
        assertArrayEquals(original, NovelAiV5ReferenceScaler.scaleForV5(original))
        assertArrayEquals(ByteArray(0), NovelAiV5ReferenceScaler.scaleForV5(ByteArray(0)))
    }
}