package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.media.SlotCenter
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelAiPromptGuardTest {
    @Test
    fun weightSpacingFixesAttachedAndYearSuffixesButKeepsRealWeights() {
        assertEquals(
            "1.2::artist:as109 ::, year 2025 ::, (masterpiece:1.2), 1.2::foo::",
            NovelAiPromptGuard.fixNumericWeightSpacing(
                "1.2::artist:as109::, year 2025::, (masterpiece:1.2), 1.2::foo::"
            )
        )
    }

    @Test
    fun characterCaptionsDropSingularSubjectMarkers() {
        assertEquals("girl, silver_hair", NovelAiPromptGuard.cleanCharacterCaption("1girl, silver_hair"))
        assertEquals("boy, black_hair", NovelAiPromptGuard.cleanCharacterCaption("1BOY, black_hair"))
        assertEquals("2girls", NovelAiPromptGuard.cleanCharacterCaption("2girls"))
    }

    @Test
    fun characterCentersClampToSafeNovelAiRange() {
        val unchanged = NovelAiPromptGuard.clampCenter(SlotCenter(0.25f, 0.75f))
        assertEquals(0.25f, unchanged.x, 0.0001f)
        assertEquals(0.75f, unchanged.y, 0.0001f)
        val clampedLow = NovelAiPromptGuard.clampCenter(SlotCenter(-1f, 0f))
        assertEquals(0.1f, clampedLow.x, 0.0001f)
        assertEquals(0.1f, clampedLow.y, 0.0001f)
        val clampedHigh = NovelAiPromptGuard.clampCenter(SlotCenter(2f, Float.NaN))
        assertEquals(0.9f, clampedHigh.x, 0.0001f)
        assertEquals(0.5f, clampedHigh.y, 0.0001f)
    }

    @Test
    fun zipReturnsLastImageWhileFirstImageRemainsCompatible() {
        val first = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1)
        val last = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 2)
        val zip = zipOf("image_0.png" to first, "image_1.jpg" to last, "meta.txt" to byteArrayOf(9))
        assertArrayEquals(last, NovelAiZipParser.extractImage(zip))
        assertArrayEquals(last, NovelAiZipParser.firstImage(zip))
        assertNull(NovelAiZipParser.firstImage(zipOf("meta.txt" to byteArrayOf(1))))
    }

    @Test
    fun extractImageAcceptsRawPngJpegAndWebp() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 5)
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1, 2)
        val webp = "RIFF".toByteArray() + byteArrayOf(0, 0, 0, 0) + "WEBP".toByteArray() + byteArrayOf(1, 2)
        assertArrayEquals(png, NovelAiZipParser.extractImage(png))
        assertArrayEquals(jpeg, NovelAiZipParser.extractImage(jpeg))
        assertArrayEquals(webp, NovelAiZipParser.extractImage(webp))
        assertEquals("image/png", NovelAiPromptGuard.sniffMediaType(png))
        assertEquals("image/jpeg", NovelAiPromptGuard.sniffMediaType(jpeg))
        assertEquals("image/webp", NovelAiPromptGuard.sniffMediaType(webp))
    }

    @Test
    fun extractImagePullsLastCompletePngFromPreviewStream() {
        val first = minimalPng(payloadTag = 1)
        val second = minimalPng(payloadTag = 2)
        val stream = byteArrayOf(0x81.toByte(), 0xA4.toByte(), 1, 2, 3) + first +
            byteArrayOf(0x55, 0x66) + second + byteArrayOf(0x77)
        assertArrayEquals(second, NovelAiZipParser.extractImage(stream))
        // A truncated trailing PNG must not replace the last complete one.
        val withTruncated = stream + first.copyOf(first.size - 4)
        assertArrayEquals(second, NovelAiZipParser.extractImage(withTruncated))
    }

    @Test
    fun candidateNativeUrlsAppendRawRootAsLastFallbackOnlyWhenUseful() {
        assertEquals(
            listOf(
                "https://relay.example.test/ai/generate-image",
                "https://relay.example.test/api/ai/generate-image",
                "https://relay.example.test/v1/ai/generate-image",
                "https://relay.example.test"
            ),
            NovelAiPromptGuard.candidateNativeUrls("https://relay.example.test/")
        )
        assertEquals(
            listOf(
                "/ai/generate-image",
                "/api/ai/generate-image",
                "/v1/ai/generate-image"
            ),
            NovelAiPromptGuard.candidateNativeUrls("   ")
        )
        // Dedup keeps every URL unique even if a caller passes a trailing endpoint suffix.
        val urls = NovelAiPromptGuard.candidateNativeUrls("https://relay.example.test/v1/")
        assertEquals(urls.distinct(), urls)
        assertEquals("https://relay.example.test/v1", urls.last())
    }

    @Test
    fun recaptchaTrialErrorIsClassifiedWithAnlasGuidance() {
        val error = AiClientException.Http(400, "Recaptcha token is required for trial generation")
        val classified = ImageGenerationErrorClassifier.classify(error)
        assertEquals(ImageFailureCategory.REQUEST_INVALID, classified.category)
        assertTrue(!classified.shouldRetry)
        assertTrue(classified.userMessage.contains("Anlas"))
        assertTrue(classified.userMessage.contains("Opus"))
        assertTrue(classified.userMessage.contains("V5"))
    }

    private fun zipOf(vararg entries: Pair<String, ByteArray>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }

    private fun minimalPng(payloadTag: Int): ByteArray {
        val output = ByteArrayOutputStream()
        output.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        val ihdr = ByteArray(13)
        ihdr[3] = payloadTag.toByte()
        writeChunk(output, "IHDR", ihdr)
        writeChunk(output, "IEND", ByteArray(0))
        return output.toByteArray()
    }

    private fun writeChunk(output: ByteArrayOutputStream, type: String, data: ByteArray) {
        val length = data.size
        output.write(byteArrayOf(
            (length ushr 24).toByte(), (length ushr 16).toByte(),
            (length ushr 8).toByte(), length.toByte()
        ))
        output.write(type.toByteArray(Charsets.US_ASCII))
        output.write(data)
        output.write(byteArrayOf(0, 0, 0, 0))
    }
}