package com.mozhi.reader.ai.client

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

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

    private val reference = ImageReferenceInput(
        spec = com.mozhi.reader.ai.media.ReferenceSpec(
            assetId = "asset-1",
            kind = com.mozhi.reader.ai.media.ReferenceKind.STYLE,
            strength = 0.7f, fidelity = 0.5f),
        bytes = byteArrayOf(1, 2, 3)
    )

    @Test
    fun maskProducesInfillActionWithMaskAndImage() {
        val payload = client().buildPayload(
            ImageRequest(prompt = "blue dress", imageToImage = true, references = listOf(reference),
                redrawStrength = 0.65f, mask = byteArrayOf(9, 9, 9)),
            "832x1216"
        )
        assertEquals("infill", payload["action"]?.jsonPrimitive?.content)
        val parameters = payload["parameters"]!!.jsonObject
        assertEquals("CQkJ", parameters["mask"]?.jsonPrimitive?.content)
        assertEquals("AQID", parameters["image"]?.jsonPrimitive?.content)
        assertEquals("0.65", parameters["strength"]?.jsonPrimitive?.content)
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
        client().buildPayload(ImageRequest(prompt = "blue dress", mask = byteArrayOf(9)), "832x1216")
    }
}