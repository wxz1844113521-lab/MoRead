package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.media.ReferenceKind
import com.mozhi.reader.ai.media.ReferenceSpec
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Base64
import okhttp3.OkHttpClient

class NovelAiImg2ImgPayloadTest {
    @Test
    fun officialClientBuildsAnImageEditPayloadFromOneSourceImage() {
        val bytes = byteArrayOf(1, 2, 3)
        val request = ImageRequest(
            prompt = "blue hour street",
            seed = 42,
            imageToImage = true,
            references = listOf(ImageReferenceInput(ReferenceSpec("edit-source", ReferenceKind.STYLE), bytes))
        )
        val client = NovelAiImageClient(
            baseUrl = "https://image.novelai.net", apiKey = "test", model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216", negativePrompt = "", httpClient = OkHttpClient()
        )

        val payload = client.buildPayload(request, "832x1216")
        val parameters = payload["parameters"]!!.jsonObject

        assertEquals("img2img", payload["action"]!!.jsonPrimitive.content)
        assertEquals(Base64.getEncoder().encodeToString(bytes), parameters["image"]!!.jsonPrimitive.content)
        assertEquals(0.6f, parameters["strength"]!!.jsonPrimitive.content.toFloat(), 0.001f)
        assertEquals(0f, parameters["noise"]!!.jsonPrimitive.content.toFloat(), 0f)
        assertEquals("42", parameters["extra_noise_seed"]!!.jsonPrimitive.content)
    }
}
