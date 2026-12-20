package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.media.ImagePromptComposer
import com.mozhi.reader.ai.media.ImagePromptFormat
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.AiProviderType
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Wave1StreamingAndClientCompatTest {

    @Test
    fun streamSupportAggregatesTextAndResetsIdleTimerOnReasoningDeltas() = runBlocking {
        val client = object : ChatApiClient {
            override fun chatStream(
                messages: List<ChatMessage>,
                tools: List<ToolSpec>,
                options: ChatOptions
            ): Flow<ChatDelta> = flow {
                delay(40)
                emit(ChatDelta.Reasoning("thinking 1"))
                delay(40)
                emit(ChatDelta.Reasoning("thinking 2"))
                delay(40)
                emit(ChatDelta.Text("1girl, "))
                delay(40)
                emit(ChatDelta.Text("solo"))
            }

            override suspend fun chat(messages: List<ChatMessage>, options: ChatOptions): String =
                error("blocking chat must not be called when stream succeeds")

            override suspend fun embed(texts: List<String>): List<FloatArray> = emptyList()
        }

        val deltas = mutableListOf<String>()
        val result = ChatStreamSupport.chatStreamingWithRetry(
            client = client,
            messages = listOf(ChatMessage(ChatRole.USER, "hi")),
            idleTimeoutMs = 90L,
            onTextDelta = { deltas += it }
        )

        assertEquals("1girl, solo", result)
        assertEquals(listOf("1girl, ", "solo"), deltas)
    }

    @Test
    fun streamSupportFallsBackToBlockingOnlyOnUnsupportedOrEmptyStreamNeverOn401Or429Or5xx() = runBlocking {
        var blockingCalls = 0
        val emptyStreamClient = object : ChatApiClient {
            override fun chatStream(
                messages: List<ChatMessage>,
                tools: List<ToolSpec>,
                options: ChatOptions
            ): Flow<ChatDelta> = emptyFlow()

            override suspend fun chat(messages: List<ChatMessage>, options: ChatOptions): String {
                blockingCalls++
                return "from-blocking"
            }

            override suspend fun embed(texts: List<String>): List<FloatArray> = emptyList()
        }
        assertEquals("from-blocking", ChatStreamSupport.chatStreamingWithRetry(emptyStreamClient, emptyList()))
        assertEquals(1, blockingCalls)

        val http404Client = object : ChatApiClient {
            override fun chatStream(
                messages: List<ChatMessage>,
                tools: List<ToolSpec>,
                options: ChatOptions
            ): Flow<ChatDelta> = flow { throw AiClientException.Http(404, "stream disabled") }

            override suspend fun chat(messages: List<ChatMessage>, options: ChatOptions): String = "blocking-404-ok"
            override suspend fun embed(texts: List<String>): List<FloatArray> = emptyList()
        }
        assertEquals("blocking-404-ok", ChatStreamSupport.chatStreamingWithRetry(http404Client, emptyList()))

        for (failure in listOf(
            AiClientException.InvalidKey(401),
            AiClientException.Http(403, "forbidden"),
            AiClientException.RateLimited(),
            AiClientException.Http(500, "internal"),
            AiClientException.Http(503, "unavailable")
        )) {
            var streamAttempts = 0
            var fallbackCalls = 0
            val strictClient = object : ChatApiClient {
                override fun chatStream(
                    messages: List<ChatMessage>,
                    tools: List<ToolSpec>,
                    options: ChatOptions
                ): Flow<ChatDelta> {
                    streamAttempts++
                    return flow { throw failure }
                }

                override suspend fun chat(messages: List<ChatMessage>, options: ChatOptions): String {
                    fallbackCalls++
                    return "must-never-run"
                }

                override suspend fun embed(texts: List<String>): List<FloatArray> = emptyList()
            }
            val caught = runCatching {
                ChatStreamSupport.chatStreamingWithRetry(
                    strictClient,
                    emptyList(),
                    maxRetries = 1,
                    sleeper = {}
                )
            }.exceptionOrNull()
            assertEquals(failure::class, caught!!::class)
            assertEquals(0, fallbackCalls)
            assertTrue(streamAttempts >= 1)
        }
    }

    @Test
    fun streamSupportRetriesTransientAndTruncatedRepliesUpToTwice() = runBlocking {
        var attempts = 0
        val waits = mutableListOf<Long>()
        val retryingClient = object : ChatApiClient {
            override fun chatStream(
                messages: List<ChatMessage>,
                tools: List<ToolSpec>,
                options: ChatOptions
            ): Flow<ChatDelta> = flow {
                attempts++
                when (attempts) {
                    1 -> throw AiClientException.Http(502, "bad gateway")
                    2 -> emit(ChatDelta.Text("<images><image><regex>a</regex>"))
                    else -> emit(ChatDelta.Text("<images><image><regex>a</regex></image></images>"))
                }
            }

            override suspend fun chat(messages: List<ChatMessage>, options: ChatOptions): String = error("unused")
            override suspend fun embed(texts: List<String>): List<FloatArray> = emptyList()
        }

        val reply = ChatStreamSupport.chatStreamingWithRetry(
            client = retryingClient,
            messages = emptyList(),
            maxRetries = 2,
            sleeper = { waits += it },
            isTruncatedReply = { !it.contains("</images>") }
        )

        assertEquals(3, attempts)
        assertEquals(listOf(1_500L, 3_000L), waits)
        assertTrue(reply.contains("</images>"))
    }

    @Test
    fun claudeClientUses8192MaxTokensMergesSameRolesAndEnsuresLeadingUser() = runBlocking {
        val captured = mutableListOf<JsonObject>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val buf = Buffer().also { chain.request().body!!.writeTo(it) }.readUtf8()
            captured += AiJson.parseToJsonElement(buf).jsonObject
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("""{"content":[{"type":"text","text":"ok"}]}""".toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        val client = ClaudeClient("https://api.anthropic.com", "key", "claude-test", http)

        client.chat(listOf(ChatMessage(ChatRole.SYSTEM, "sys only")))
        val sysOnlyReq = captured.removeAt(0)
        assertTrue(sysOnlyReq["max_tokens"]!!.jsonPrimitive.content.toInt() >= 8192)
        val sysOnlyTurns = sysOnlyReq["messages"]!!.jsonArray
        assertEquals(1, sysOnlyTurns.size)
        assertEquals("user", sysOnlyTurns[0].jsonObject["role"]!!.jsonPrimitive.content)

        val mergedTurns = client.encodeTurns(
            listOf(
                ChatMessage(ChatRole.ASSISTANT, "prefill"),
                ChatMessage(ChatRole.ASSISTANT, "more assistant"),
                ChatMessage(ChatRole.USER, "u1"),
                ChatMessage(ChatRole.USER, "u2")
            )
        )
        assertEquals(3, mergedTurns.size)
        assertEquals("user", mergedTurns[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("assistant", mergedTurns[1].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals(2, mergedTurns[1].jsonObject["content"]!!.jsonArray.size)
        assertEquals("user", mergedTurns[2].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals(2, mergedTurns[2].jsonObject["content"]!!.jsonArray.size)
    }

    @Test
    fun geminiClientMergesAdjacentSameRoleAndAddsMinimalUserWhenSystemOnly() = runBlocking {
        val captured = mutableListOf<JsonObject>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val buf = Buffer().also { chain.request().body!!.writeTo(it) }.readUtf8()
            captured += AiJson.parseToJsonElement(buf).jsonObject
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("""{"candidates":[{"content":{"parts":[{"text":"ok"}]}}]}""".toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        val client = GeminiClient("https://generativelanguage.googleapis.com", "key", "gemini-2.5-pro", http)

        client.chat(listOf(ChatMessage(ChatRole.SYSTEM, "sys only")))
        val sysOnlyContents = captured.removeAt(0)["contents"]!!.jsonArray
        assertEquals(1, sysOnlyContents.size)
        assertEquals("user", sysOnlyContents[0].jsonObject["role"]!!.jsonPrimitive.content)

        client.chat(
            listOf(
                ChatMessage(ChatRole.SYSTEM, "sys"),
                ChatMessage(ChatRole.USER, "u1"),
                ChatMessage(ChatRole.USER, "u2"),
                ChatMessage(ChatRole.ASSISTANT, "a1"),
                ChatMessage(ChatRole.ASSISTANT, "a2")
            )
        )
        val mergedContents = captured.removeAt(0)["contents"]!!.jsonArray
        assertEquals(2, mergedContents.size)
        assertEquals("user", mergedContents[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals(2, mergedContents[0].jsonObject["parts"]!!.jsonArray.size)
        assertEquals("model", mergedContents[1].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals(2, mergedContents[1].jsonObject["parts"]!!.jsonArray.size)
    }

    @Test
    fun weightBlocksSurviveSanitizationAndNormalizeAndImagePromptComposerStripsThink() = runBlocking {
        assertEquals(
            "1.3::silver hair, blue eyes::, white dress",
            ImageClientSupport.sanitizeEnglishTags("1.3::silver hair, 中文注释, blue eyes::, 中文, white dress")
        )
        assertEquals(
            "solo",
            ImageClientSupport.sanitizeEnglishTags("1.3::纯中文::, solo")
        )
        assertEquals(
            "1.3::silver hair, blue eyes::, white dress",
            ImagePromptComposer.normalizeDanbooruTags("1.3::silver hair, blue eyes::, white dress.")
        )

        val factory = mockk<AiClientFactory>()
        val store = mockk<ImageApiSettingsStore>()
        val chat = mockk<ChatApiClient>()
        val provider = AiProviderEntity(1, "p", "https://example.test/v1", "k", AiProviderType.CHAT, createdAt = 0)
        coEvery { factory.forRole(ModelRole.IMAGE_PROMPT) } returns
            ResolvedChatClient(chat, ChatOptions.Default, provider, "think-model")
        coEvery { store.current() } returns ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full")
        every { chat.chatStream(any(), any(), any()) } returns flowOf(
            ChatDelta.Text("<think>先用中文思考一下</think>\n1.3::silver hair, blue eyes::, white dress")
        )
        val composer = ImagePromptComposer(factory, store)

        val composed = composer.compose("银发蓝眼少女", ImagePromptFormat.NOVELAI_DANBOORU)
        assertEquals("1.3::silver hair, blue eyes::, white dress", composed)
        assertFalse(composed.contains("思考"))

        every { chat.chatStream(any(), any(), any()) } returns flowOf(
            ChatDelta.Text("<reasoning>English reasoning block</reasoning>A girl with silver hair in rain.")
        )
        val revised = composer.revise(
            "A girl with silver hair.",
            "加上雨夜",
            ImageApiSettings(provider = ImageApiProvider.OPENAI_IMAGES)
        )
        assertEquals("A girl with silver hair in rain.", revised)
        coVerify(exactly = 0) { chat.chat(any(), any()) }
    }
}
