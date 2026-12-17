package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.media.ReferenceKind
import com.mozhi.reader.ai.media.ReferenceSpec
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelAiVibePayloadTest {
    private fun client(
        model: String = "nai-diffusion-4-5-full",
        baseUrl: String = "https://image.novelai.net"
    ) = NovelAiImageClient(
        baseUrl = baseUrl,
        apiKey = "test",
        model = model,
        defaultSize = "832x1216",
        positivePrompt = "",
        negativePrompt = "",
        httpClient = OkHttpClient()
    )

    @Test fun emptyVibeTransfersDoNotInjectAnyReferencePayloadFields() {
        val parameters = client().buildPayload(ImageRequest(prompt = "rainy street"), "832x1216")["parameters"]!!.jsonObject

        assertFalse(parameters.containsKey("reference_image_multiple"))
        assertFalse(parameters.containsKey("reference_information_extracted_multiple"))
        assertFalse(parameters.containsKey("reference_strength_multiple"))
    }

    @Test fun multipleVibeTransfersBuildParallelPayloadArrays() {
        val request = ImageRequest(
            prompt = "rainy street",
            vibeTransfers = listOf(
                VibeTransferInput(byteArrayOf(1, 2, 3), informationExtracted = 1f, referenceStrength = 0.6f),
                VibeTransferInput(byteArrayOf(4, 5), informationExtracted = 0.35f, referenceStrength = 0.85f)
            )
        )
        val payload = client().buildPayload(request, "832x1216")
        val parameters = payload["parameters"]!!.jsonObject
        val images = parameters["reference_image_multiple"]!!.jsonArray.map { it.jsonPrimitive.content }
        val info = parameters["reference_information_extracted_multiple"]!!.jsonArray.map { it.jsonPrimitive.content.toFloat() }
        val strengths = parameters["reference_strength_multiple"]!!.jsonArray.map { it.jsonPrimitive.content.toFloat() }

        assertEquals(listOf("AQID", "BAU="), images)
        assertEquals(2, info.size)
        assertEquals(1f, info[0], 0.0001f)
        assertEquals(0.35f, info[1], 0.0001f)
        assertEquals(2, strengths.size)
        assertEquals(0.6f, strengths[0], 0.0001f)
        assertEquals(0.85f, strengths[1], 0.0001f)
        assertEquals("generate", payload["action"]!!.jsonPrimitive.content)
    }

    @Test fun vibeWeightsAreClampedAndNonFiniteUsesDefaults() {
        val request = ImageRequest(
            prompt = "rainy street",
            vibeTransfers = listOf(
                VibeTransferInput(byteArrayOf(1), informationExtracted = 5f, referenceStrength = -1f),
                VibeTransferInput(byteArrayOf(2), informationExtracted = Float.NaN,
                    referenceStrength = Float.POSITIVE_INFINITY)
            )
        )
        val parameters = client().buildPayload(request, "832x1216")["parameters"]!!.jsonObject
        val info = parameters["reference_information_extracted_multiple"]!!.jsonArray.map { it.jsonPrimitive.content.toFloat() }
        val strengths = parameters["reference_strength_multiple"]!!.jsonArray.map { it.jsonPrimitive.content.toFloat() }

        assertEquals(1f, info[0], 0.0001f)
        assertEquals(1f, info[1], 0.0001f)
        assertEquals(0f, strengths[0], 0.0001f)
        assertEquals(0.6f, strengths[1], 0.0001f)
    }

    @Test fun vibeTransfersValidateBytesCountCapabilitiesAndConflicts() {
        val emptyBytes = ImageRequest(prompt = "x", vibeTransfers = listOf(VibeTransferInput(ByteArray(0))))
        assertTrue(runCatching { client().buildPayload(emptyBytes, "832x1216") }.isFailure)

        val tooMany = ImageRequest(prompt = "x",
            vibeTransfers = List(5) { VibeTransferInput(byteArrayOf(1)) })
        assertTrue(runCatching { client().buildPayload(tooMany, "832x1216") }.isFailure)

        val unsupported = ImageRequest(prompt = "x", vibeTransfers = listOf(VibeTransferInput(byteArrayOf(1))))
        assertTrue(runCatching { client(model = "nai-diffusion-3-full").buildPayload(unsupported, "832x1216") }.isFailure)

        val character = ImageReferenceInput(
            spec = ReferenceSpec("char", ReferenceKind.CHARACTER, strength = 0.5f),
            bytes = byteArrayOf(1, 2, 3)
        )
        val conflict = ImageRequest(prompt = "x", references = listOf(character),
            vibeTransfers = listOf(VibeTransferInput(byteArrayOf(1))))
        assertTrue(runCatching { client().buildPayload(conflict, "832x1216") }.isFailure)

        val style = ImageReferenceInput(
            spec = ReferenceSpec("style", ReferenceKind.STYLE, strength = 0.7f),
            bytes = byteArrayOf(1, 2, 3),
            encodedVibe = true
        )
        val styleConflict = ImageRequest(prompt = "x", references = listOf(style),
            vibeTransfers = listOf(VibeTransferInput(byteArrayOf(1))))
        assertTrue(runCatching { client().buildPayload(styleConflict, "832x1216") }.isFailure)
    }

    @Test fun legacyStyleReferencesStillProduceVibePayloadWhenNewListIsEmpty() {
        val style = ImageReferenceInput(
            spec = ReferenceSpec("style", ReferenceKind.STYLE, strength = 0.7f),
            bytes = byteArrayOf(1, 2, 3),
            encodedVibe = true
        )
        val parameters = client().buildPayload(
            ImageRequest(prompt = "rainy street", references = listOf(style)), "832x1216"
        )["parameters"]!!.jsonObject

        assertEquals("AQID", parameters["reference_image_multiple"]!!.jsonArray.single().jsonPrimitive.content)
        assertEquals(1f,
            parameters["reference_information_extracted_multiple"]!!.jsonArray.single().jsonPrimitive.content.toFloat(),
            0.0001f)
        assertEquals(0.7f,
            parameters["reference_strength_multiple"]!!.jsonArray.single().jsonPrimitive.content.toFloat(),
            0.0001f)
    }
}