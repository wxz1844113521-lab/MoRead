package com.mozhi.reader.ai.client

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClientAuthenticationTest {
    private val extraJson =
        """{"headers":{"aUtHoRiZaTiOn":"Bearer stale-fixture","X-Custom":"retained"}}"""
    private val messages = listOf(ChatMessage(ChatRole.USER, "rainy street"))

    @Test
    fun savedKeyWinsOverCustomAuthorizationForChat() = runBlocking {
        for (responses in listOf(false, true)) {
            var requests = 0
            val http = fakeHttp { request ->
                requests++
                assertEquals("retained", request.header("X-Custom"))
                val authenticated = request.header("Authorization") == "Bearer fixture-key"
                reply(request, if (authenticated) 200 else 401, if (responses) {
                    """{"output":[{"type":"message","content":[{"type":"output_text","text":"rain"}]}]}"""
                } else {
                    """{"choices":[{"message":{"role":"assistant","content":"rain"}}]}"""
                })
            }

            assertEquals("rain", client(responses, http).chat(messages, ChatOptions.fromExtraJson(extraJson)))
            assertEquals(1, requests)
        }
    }

    @Test
    fun savedKeyWinsOverCustomAuthorizationForEmbeddings() = runBlocking {
        for (responses in listOf(false, true)) {
            val http = fakeHttp { request ->
                assertEquals("retained", request.header("X-Custom"))
                assertEquals(listOf("Bearer fixture-key"), request.headers.values("Authorization"))
                reply(request, 200, """{"data":[{"index":0,"embedding":[1.0]}]}""")
            }

            assertEquals(listOf(1f), client(responses, http).embed(listOf("rain")).single().toList())
        }
    }

    @Test
    fun savedKeyWinsOverCustomAuthorizationForStreaming() = runBlocking {
        for (responses in listOf(false, true)) {
            var requests = 0
            val http = fakeHttp { request ->
                requests++
                assertEquals("retained", request.header("X-Custom"))
                assertEquals(listOf("Bearer fixture-key"), request.headers.values("Authorization"))
                reply(request, 200, if (responses) {
                    "event: response.completed\ndata: {\"response\":{\"output\":[]}}\n\n"
                } else {
                    "data: [DONE]\n\n"
                }, "text/event-stream")
            }

            client(responses, http).chatStream(messages, options = ChatOptions.fromExtraJson(extraJson)).toList()
            assertEquals(1, requests)
        }
    }

    @Test
    fun authenticationFailuresKeepStatusAndUpstreamDetail() = runBlocking {
        for (responses in listOf(false, true)) {
            for (status in listOf(401, 403)) {
                val http = fakeHttp { request ->
                    reply(request, status, """{"error":{"message":"model access denied","code":"scope_denied"}}""")
                }

                val failure = runCatching { client(responses, http).chat(messages) }.exceptionOrNull()

                assertTrue(failure is AiClientException.InvalidKey)
                assertEquals(status, (failure as AiClientException.InvalidKey).code)
                assertTrue(failure.message.orEmpty().contains("model access denied [scope_denied]"))
            }
        }
    }

    @Test
    fun vibeAuthenticationFailureKeepsActualImageEndpointAndDetail() = runBlocking {
        for (status in listOf(401, 403)) {
            var requests = 0
            val http = fakeHttp { request ->
                requests++
                assertEquals("/ai/encode-vibe", request.url.encodedPath)
                assertEquals("Bearer image-fixture-key", request.header("Authorization"))
                reply(request, status, """{"message":"vibe access denied"}""")
            }
            val client = NovelAiImageClient(
                baseUrl = "https://image.novelai.net",
                apiKey = "image-fixture-key",
                model = "nai-diffusion-4-5-full",
                defaultSize = "832x1216",
                negativePrompt = "",
                httpClient = http
            )

            val failure = runCatching { client.encodeVibe(byteArrayOf(1, 2, 3), 1f) }.exceptionOrNull()

            assertTrue(failure is AiClientException.InvalidKey)
            assertEquals(status, (failure as AiClientException.InvalidKey).code)
            assertTrue(failure.message.orEmpty().contains("vibe access denied"))
            assertEquals(1, requests)
        }
    }

    private fun client(responses: Boolean, http: OkHttpClient): ChatApiClient = if (responses) {
        OpenAiResponsesClient("https://fixture.test/v1", "fixture-key", "prompt-model", http,
            extraJson = extraJson)
    } else {
        OpenAiCompatClient("https://fixture.test/v1", "fixture-key", "prompt-model", http,
            extraJson = extraJson)
    }

    private fun fakeHttp(handler: (Request) -> Response): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain -> handler(chain.request()) }
        .build()

    private fun reply(request: Request, status: Int, body: String, type: String = "application/json"): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(status)
            .message("fixture")
            .body(body.toResponseBody(type.toMediaType()))
            .build()
}
