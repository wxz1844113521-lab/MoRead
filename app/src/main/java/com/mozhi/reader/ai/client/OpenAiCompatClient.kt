package com.mozhi.reader.ai.client

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.encodeToJsonElement
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import org.jsoup.Jsoup
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

/**
 * OpenAI-compatible dialect (`/chat/completions`, `/embeddings`), the lingua franca of DeepSeek,
 * SiliconFlow, OpenRouter and most aggregators.
 */
class OpenAiCompatClient(
    baseUrl: String,
    private val apiKey: String,
    private val model: String,
    httpClient: OkHttpClient,
    private val chatEndpointPath: String = "",
    private val embeddingEndpointPath: String = "",
    extraJson: String = "{}"
) : ChatApiClient {

    private val base = normalizeBase(baseUrl)
    private val streamingClient = httpClient.newBuilder()
        .readTimeout(STREAM_READ_TIMEOUT_S, TimeUnit.SECONDS)
        .build()
    private val plainClient = httpClient.newBuilder()
        .readTimeout(STREAM_READ_TIMEOUT_S, TimeUnit.SECONDS)
        .build()
    private val requestOverrides = RequestOverrides.parse(extraJson)

    override fun chatStream(
        messages: List<ChatMessage>,
        tools: List<ToolSpec>,
        options: ChatOptions
    ): Flow<ChatDelta> =
        callbackFlow {
            val request = buildChatRequest(messages, tools, options, stream = true)
            val toolCalls = OpenAiToolCallAccumulator()
            fun finish() {
                if (!toolCalls.isEmpty()) trySend(ChatDelta.ToolCalls(toolCalls.build()))
                close()
            }
            val source = EventSources.createFactory(streamingClient).newEventSource(
                request,
                object : EventSourceListener() {
                    override fun onEvent(
                        eventSource: EventSource,
                        id: String?,
                        type: String?,
                        data: String
                    ) {
                        if (data == DONE_MARKER) {
                            finish()
                            return
                        }
                        parseChatUsage(data, ApiDialect.OPENAI)?.let { trySend(it) }
                        val chunk = runCatching {
                            AiJson.decodeFromString(ChatCompletionChunk.serializer(), data)
                        }.getOrNull() ?: return
                        val choice = chunk.choices.firstOrNull() ?: return
                        choice.delta.reasoningText?.let { trySend(ChatDelta.Reasoning(it)) }
                        choice.delta.content
                            ?.takeIf(String::isNotEmpty)
                            ?.let { trySend(ChatDelta.Text(it)) }
                        toolCalls.accept(choice.delta.toolCalls, choice.delta.reasoningDetails)
                    }

                    override fun onClosed(eventSource: EventSource) {
                        finish()
                    }

                    override fun onFailure(
                        eventSource: EventSource,
                        t: Throwable?,
                        response: Response?
                    ) {
                        close(sseFailure(t, response))
                    }
                }
            )
            awaitClose { source.cancel() }
        }

    override suspend fun chat(messages: List<ChatMessage>, options: ChatOptions): String {
        val body = execute(plainClient, buildChatRequest(messages, emptyList(), options, stream = false))
        val response = AiJson.decodeFromString(ChatCompletionResponse.serializer(), body)
        val choice = response.choices.firstOrNull()
        val content = choice?.message?.content?.takeIf(String::isNotBlank)
        if (choice?.finishReason.equals("content_filter", ignoreCase = true)) {
            throw AiClientException.ContentFiltered(content)
        }
        return content ?: throw AiClientException.Empty()
    }

    override suspend fun embed(texts: List<String>): List<FloatArray> {
        if (texts.isEmpty()) return emptyList()
        val payload = AiJson.encodeToJsonElement(EmbeddingRequest(model, texts))
            .jsonObject
            .mergeExtras(requestOverrides.body)
        val request = jsonRequest(
            endpointUrl(embeddingEndpointPath, "/embeddings"),
            payload,
            requestOverrides.headers
        )
        val body = execute(plainClient, request)
        val response = AiJson.decodeFromString(EmbeddingResponse.serializer(), body)
        if (response.data.size != texts.size) {
            throw AiClientException.Malformed("embedding 数量与输入不一致")
        }
        return response.data.sortedBy { it.index }.map { it.embedding.toFloatArray() }
    }

    private fun buildChatRequest(
        messages: List<ChatMessage>,
        tools: List<ToolSpec>,
        options: ChatOptions,
        stream: Boolean
    ): Request {
        val payload = AiJson.encodeToJsonElement(
            ChatCompletionRequest(
                model = model,
                messages = messages.map { message ->
                    WireRequestMessage(
                        role = message.role.wire,
                        content = message.openAiContentElement(),
                        toolCalls = message.toolCalls.takeIf { it.isNotEmpty() }?.map { call ->
                            WireToolCall(
                                id = call.id,
                                type = "function",
                                function = WireToolFunction(name = call.name, arguments = call.arguments),
                                extraContent = call.extraContent
                            )
                        },
                        toolCallId = message.toolCallId,
                        reasoningDetails = message.toolCalls.firstOrNull { it.reasoningDetails.isNotEmpty() }
                            ?.reasoningDetails
                    )
                },
                temperature = options.temperature,
                maxTokens = options.maxTokens,
                reasoningEffort = options.reasoning?.wire,
                tools = tools.takeIf { it.isNotEmpty() }?.map { tool ->
                    WireToolCall(
                        type = "function",
                        function = WireToolFunction(
                            name = tool.name,
                            description = tool.description,
                            parameters = tool.parameters
                        )
                    )
                },
                stream = stream,
                streamOptions = if (stream) JsonObject(mapOf("include_usage" to kotlinx.serialization.json.JsonPrimitive(true))) else null
            )
        ).jsonObject.let { encoded ->
            val withTopP = options.topP?.let {
                encoded.mergeExtras(
                    JsonObject(mapOf("top_p" to kotlinx.serialization.json.JsonPrimitive(it)))
                )
            } ?: encoded
            withTopP.mergeExtras(options.extraBody)
        }
        return jsonRequest(
            endpointUrl(chatEndpointPath, "/chat/completions"),
            payload,
            options.extraHeaders
        )
    }

    private fun endpointUrl(configured: String, fallback: String): String =
        "$base/${configured.ifBlank { fallback }.trimStart('/')}"

    private fun jsonRequest(
        url: String,
        payload: JsonObject,
        extraHeaders: Map<String, String>
    ): Request = Request.Builder()
        .url(url)
        .header("Accept", "application/json")
        .apply { extraHeaders.forEach { (key, value) -> header(key, value) } }
        .header("Authorization", "Bearer $apiKey")
        .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
        .build()

    private companion object {
        const val DONE_MARKER = "[DONE]"
        const val STREAM_READ_TIMEOUT_S = 300L
    }
}

internal val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

/** Reads a successful body or throws the mapped dialect-agnostic error. */
internal suspend fun execute(
    client: OkHttpClient,
    request: Request,
    errorMapper: (Int, String?) -> AiClientException = ::httpError
): String =
    withContext(Dispatchers.IO) {
        try {
            client.newCall(request).awaitBody(errorMapper)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            throw mapTransportError(error)
        }
    }

internal fun sseFailure(t: Throwable?, response: Response?): AiClientException {
    if (response != null) {
        val detail = runCatching { response.body?.string() }.getOrNull()
        if (!response.isSuccessful) return httpError(response.code, extractErrorMessage(detail))
    }
    return when (t) {
        null -> AiClientException.Network()
        else -> mapTransportError(t)
    }
}

/** Pulls a human message out of any dialect's error envelope. */
internal fun extractErrorMessage(body: String?): String? {
    val raw = body?.trim().orEmpty()
    if (raw.isBlank()) return null
    val parsed = runCatching { AiJson.parseToJsonElement(raw) }.getOrNull()
    return normalizeErrorText(parsed?.let(::findErrorMessage) ?: raw)
}

private val ERROR_MESSAGE_KEYS = listOf(
    "message", "msg", "detail", "error_description", "reason", "error_msg"
)
private val ERROR_NESTED_KEYS = listOf("error", "errors", "details", "data")
private val ERROR_CODE_KEYS = listOf("code", "type", "error_code")
private val HTML_TAG_PATTERN = Regex("""<\s*/?\s*[a-zA-Z][^>]*>""")
private const val MAX_ERROR_TEXT = 320

private fun findErrorMessage(element: JsonElement, depth: Int = 0): String? {
    if (depth > 4) return null
    return when (element) {
        is JsonPrimitive -> element.contentOrNull
            ?.takeIf { it.isNotBlank() && it != "null" }
        is JsonArray -> element.firstNotNullOfOrNull { findErrorMessage(it, depth + 1) }
        is JsonObject -> {
            val message = ERROR_MESSAGE_KEYS.firstNotNullOfOrNull { key ->
                (element[key] as? JsonPrimitive)?.contentOrNull
                    ?.takeIf(String::isNotBlank)
            }
            val code = ERROR_CODE_KEYS.firstNotNullOfOrNull { key ->
                (element[key] as? JsonPrimitive)?.contentOrNull
                    ?.takeIf(String::isNotBlank)
            }
            when {
                message != null && code != null && !message.contains(code, ignoreCase = true) ->
                    "$message [$code]"
                message != null -> message
                else -> ERROR_NESTED_KEYS.firstNotNullOfOrNull { key ->
                    element[key]?.let { findErrorMessage(it, depth + 1) }
                } ?: code
            }
        }
    }
}

private fun normalizeErrorText(raw: String): String? {
    val candidate = raw.trim()
    if (candidate.isBlank()) return null
    val withoutMarkup = if (HTML_TAG_PATTERN.containsMatchIn(candidate)) {
        runCatching { Jsoup.parse(candidate.take(64 * 1024)).text() }
            .getOrElse { candidate.replace(HTML_TAG_PATTERN, " ") }
    } else {
        candidate
    }
    return withoutMarkup
        .replace(Regex("""\s+"""), " ")
        .trim()
        .take(MAX_ERROR_TEXT)
        .ifBlank { null }
}

private suspend fun Call.awaitBody(
    errorMapper: (Int, String?) -> AiClientException
): String = suspendCancellableCoroutine { continuation ->
    // Keep cancellation attached until the body is consumed, not only until headers arrive.
    // Otherwise a slow body keeps a timed-out annotation job holding the sole worker.
    continuation.invokeOnCancellation { runCatching(::cancel) }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (continuation.isActive) continuation.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            try {
                val body = response.use {
                    val text = it.body?.string().orEmpty()
                    if (!it.isSuccessful) {
                        val mapped = errorMapper(it.code, extractErrorMessage(text))
                        val retryAfter = OpenAiImageResponseSupport.parseRetryAfterSeconds(it.header("Retry-After"))
                        throw if (mapped is AiClientException.RateLimited && mapped.retryAfterSeconds == null && retryAfter != null) {
                            AiClientException.RateLimited(retryAfter)
                        } else {
                            mapped
                        }
                    }
                    if (text.isBlank()) throw AiClientException.Empty()
                    text
                }
                continuation.resumeWith(Result.success(body))
            } catch (error: Exception) {
                if (continuation.isActive) continuation.resumeWithException(error)
            }
        }
    })
}
