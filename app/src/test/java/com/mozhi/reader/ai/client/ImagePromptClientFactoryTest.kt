package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.novel.GenerationRequestSnapshot
import com.mozhi.reader.ai.provider.AiProviderRepository
import com.mozhi.reader.core.database.dao.AiProviderDao
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.core.media.*
import com.mozhi.reader.core.security.ApiKeyStore
import io.mockk.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

/** Exercise the real factory and outgoing HTTP body without opening a network connection. */
class ImagePromptClientFactoryTest {
    private val settings = mockk<ImageApiSettingsStore>()
    private val keys = mockk<ApiKeyStore>()
    private val dao = mockk<AiProviderDao>()
    private val providers = mockk<AiProviderRepository>()
    private val bodies = mutableListOf<JsonObject>()
    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        bodies += Json.parseToJsonElement(Buffer().also { request.body!!.writeTo(it) }.readUtf8()).jsonObject
        val json = if (request.url.encodedPath.endsWith("chat/completions")) {
            """{"choices":[{"message":{"images":[{"image_url":{"url":"data:image/png;base64,AQID"}}]}}]}"""
        } else """{"data":[{"b64_json":"AQID"}]}"""
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(json.toResponseBody("application/json".toMediaType())).build()
    }.build()

    private fun factory(): AiClientFactory {
        coEvery { settings.migrateCredentials(any()) } just Runs
        every { keys.get(any()) } returns "fixture-key"
        return AiClientFactory(dao, providers, mockk(), settings, keys, http, mockk())
    }

    private fun plan(provider: ImageApiProvider) = ImageApiSettings(
        provider = provider, baseUrl = "https://fixture.test/v1",
        model = if (provider == ImageApiProvider.NOVELAI) "nai-diffusion-4-5-full" else "image-model",
        systemPrompt = "PLAN_SYSTEM", userMessagePrefix = "plan_opening",
        positivePrompt = "unused_positive", negativePrompt = ""
    )

    @Test fun snapshotsAppendThePlanOpeningExactlyOnceForEverySupportedProtocol() = runBlocking {
        val clients = factory()
        val recipe = ImageRecipe(promptOverride = "reading, book", exactRequest = true)
        val snapshot = GenerationRequestSnapshot(recipe, emptyList(), 23, "", 5f, "", "", true)
        for (provider in listOf(ImageApiProvider.OPENAI_IMAGES, ImageApiProvider.OPENAI_CHAT, ImageApiProvider.NOVELAI)) {
            coEvery { settings.current() } returns plan(provider)
            val resolved = clients.imageGenerationForRequest(null, snapshot)
            resolved.client.generateImages(ImageRequest(recipe.promptOverride, size = "832x1216"))
            val body = bodies.last()
            val prompt = if (provider == ImageApiProvider.OPENAI_CHAT) {
                val messages = body.getValue("messages").jsonArray
                assertEquals("PLAN_SYSTEM", messages.first().jsonObject.getValue("content").jsonPrimitive.content)
                messages.last().jsonObject.getValue("content").jsonPrimitive.content
            } else body.getValue("prompt").jsonPrimitive.content
            assertEquals(provider.name, 1, Regex("plan_opening").findAll(prompt).count())
            assertTrue(prompt.contains("reading, book"))
            assertFalse(prompt.contains("unused_positive"))
        }
    }

    @Test fun assignedImageModelKeepsTheCurrentPlansInstructions() = runBlocking {
        val clients = factory()
        coEvery { settings.current() } returns plan(ImageApiProvider.OPENAI_IMAGES).copy(baseUrl = "", model = "")
        val provider = AiProviderEntity(id = 7, name = "fixture", baseUrl = "https://fixture.test/v1",
            apiKeyAlias = "fixture", type = AiProviderType.IMAGE, createdAt = 0)
        val model = AiModelEntity(id = 8, providerId = 7, modelName = "assigned-image", type = AiModelType.IMAGE, createdAt = 0)
        coEvery { dao.getAssignment(ModelRole.IMAGE) } returns ModelAssignmentEntity(ModelRole.IMAGE, 8)
        coEvery { dao.getModel(8) } returns model
        coEvery { dao.getProvider(7) } returns provider
        coEvery { providers.apiKeyFor(provider) } returns "fixture-key"

        clients.imageGeneration().client.generateImages("reading, book")

        val prompt = bodies.single().getValue("prompt").jsonPrimitive.content
        assertTrue(prompt.contains("PLAN_SYSTEM"))
        assertTrue(prompt.contains("plan_opening"))
        assertTrue(prompt.endsWith("reading, book"))
    }
}
