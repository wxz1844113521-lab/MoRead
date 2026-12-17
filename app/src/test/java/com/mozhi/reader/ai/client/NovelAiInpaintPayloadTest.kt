package com.mozhi.reader.ai.client

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Base64

class NovelAiInpaintPayloadTest {
    private fun client() = NovelAiImageClient(
        baseUrl = "https://image.novelai.net",
        apiKey = "k",
        model = "nai-diffusion-4-5-full",
        defaultSize = "832x1216",
        positivePrompt = "",
        negativePrompt = "",
        httpClient = OkHttpClient()
    )

    private fun pngHeader(width: Int, height: Int): ByteArray {
        val header = ByteArray(24)
        byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A).copyInto(header, 0)
        header[11] = 13.toByte()
        "IHDR".encodeToByteArray().copyInto(header, 12)
        header[16] = (width ushr 24).toByte()
        header[17] = (width ushr 16).toByte()
        header[18] = (width ushr 8).toByte()
        header[19] = width.toByte()
        header[20] = (height ushr 24).toByte()
        header[21] = (height ushr 16).toByte()
        header[22] = (height ushr 8).toByte()
        header[23] = height.toByte()
        return header
    }

    private val reference = ImageReferenceInput(
        spec = com.mozhi.reader.ai.media.ReferenceSpec(
            assetId = "asset-1",
            kind = com.mozhi.reader.ai.media.ReferenceKind.STYLE,
            strength = 0.7f, fidelity = 0.5f),
        bytes = byteArrayOf(1, 2, 3)
    )

    @Test
    fun maskProducesInfillActionWithMaskAndImage() {
        val mask = pngHeader(832, 1216)
        val payload = client().buildPayload(
            ImageRequest(prompt = "blue dress", imageToImage = true, references = listOf(reference),
                redrawStrength = 0.65f, mask = mask),
            "832x1216"
        )
        assertEquals("infill", payload["action"]?.jsonPrimitive?.content)
        val parameters = payload["parameters"]!!.jsonObject
        assertEquals(Base64.getEncoder().encodeToString(mask), parameters["mask"]?.jsonPrimitive?.content)
        assertEquals("AQID", parameters["image"]?.jsonPrimitive?.content)
        assertEquals("0.65", parameters["strength"]?.jsonPrimitive?.content)
    }

    @Test
    fun sameAspectWithDifferentAlignedResolutionIsAccepted() {
        val payload = client().buildPayload(
            ImageRequest(prompt = "blue dress", imageToImage = true, references = listOf(reference),
                mask = pngHeader(1024, 1536)),
            "832x1216"
        )
        assertEquals("infill", payload["action"]?.jsonPrimitive?.content)
    }

    @Test(expected = IllegalArgumentException::class)
    fun squareMaskForPortraitTargetIsRejected() {
        client().buildPayload(
            ImageRequest(prompt = "blue dress", imageToImage = true, references = listOf(reference),
                mask = pngHeader(512, 512)),
            "832x1216"
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun unalignedMaskDimensionsAreRejected() {
        client().buildPayload(
            ImageRequest(prompt = "blue dress", imageToImage = true, references = listOf(reference),
                mask = pngHeader(500, 750)),
            "832x1216"
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun nonImageMaskPayloadIsRejected() {
        client().buildPayload(
            ImageRequest(prompt = "blue dress", imageToImage = true, references = listOf(reference),
                mask = byteArrayOf(9, 9, 9)),
            "832x1216"
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun maskAspectMismatchingReferenceImageIsRejected() {
        val squareReference = reference.copy(bytes = pngHeader(1024, 1024))
        client().buildPayload(
            ImageRequest(prompt = "blue dress", imageToImage = true, references = listOf(squareReference),
                mask = pngHeader(832, 1216)),
            "832x1216"
        )
    }

    @Test
    fun parseRasterDimensionsReadsPngAndJpegHeaders() {
        assertEquals(RasterDimensions(832, 1216), parseRasterDimensions(pngHeader(832, 1216)))
        val jpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(),
            0xFF.toByte(), 0xC0.toByte(), 0x00, 0x11, 0x08, 0x04, 0xC0.toByte(), 0x03, 0x40,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00
        )
        assertEquals(RasterDimensions(832, 1216), parseRasterDimensions(jpeg))
    }

    @Test
    fun imageToImageWithoutMaskStaysImg2Img() {
        val payload = client().buildPayload(
            ImageRequest(prompt = "blue dress", imageToImage = true, references = listOf(reference)),
            "832x1216"
        )
        assertEquals("img2img", payload["action"]?.jsonPrimitive?.content)
        val parameters = payload["parameters"]!!.jsonObject
        assertTrue(parameters["mask"] == null)
    }

    @Test(expected = IllegalArgumentException::class)
    fun maskWithoutImageIsRejected() {
        client().buildPayload(ImageRequest(prompt = "blue dress", mask = pngHeader(832, 1216)), "832x1216")
    }
}