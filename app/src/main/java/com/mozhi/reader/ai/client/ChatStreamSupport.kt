package com.mozhi.reader.ai.client

import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Raised when an SSE stream emits no delta within the allowed idle window. */
class StreamIdleTimeoutException(val idleTimeoutMs: Long) :
    TimeoutException("流式响应超过 ${idleTimeoutMs}ms 无新数据")

/**
 * Collects [flow] while resetting an idle timer on every emitted delta (including reasoning and
 * usage frames) so long-running thinking models stay alive up to [idleTimeoutMs].
 */
internal suspend fun <T> collectStreamWithIdleTimeout(
    flow: Flow<T>,
    idleTimeoutMs: Long = ChatStreamSupport.DEFAULT_STREAM_IDLE_TIMEOUT_MS,
    onDelta: suspend (T) -> Unit
) {
    require(idleTimeoutMs > 0) { "idleTimeoutMs 必须大于 0" }
    coroutineScope {
        val channel = Channel<T>(Channel.UNLIMITED)
        val rawCancellation = AtomicReference<CancellationException?>(null)
        val upstream = launch {
            try {
                flow.collect { channel.send(it) }
                channel.close()
            } catch (error: Throwable) {
                if (error is CancellationException) {
                    rawCancellation.compareAndSet(null, error)
                }
                channel.close(error)
            }
        }
        try {
            while (true) {
                val received = withTimeoutOrNull(idleTimeoutMs) { channel.receiveCatching() }
                    ?: throw StreamIdleTimeoutException(idleTimeoutMs)
                if (received.isClosed) {
                    rawCancellation.get()?.let { throw it }
                    received.exceptionOrNull()?.let { throw it }
                    break
                }
                onDelta(received.getOrThrow())
            }
        } finally {
            upstream.cancel()
        }
    }
}

/**
 * Shared streaming aggregation + controlled backoff retry for planning and prompt-rewriting calls:
 * 1. Prefers [ChatApiClient.chatStream] with a 300s idle window (refreshed by [ChatDelta.Reasoning]).
 * 2. Falls back to long-timeout [ChatApiClient.chat] ONLY when the channel explicitly rejects
 *    streaming (HTTP 400/404/405, [AiClientException.Unsupported], or an empty-stream protocol error).
 * 3. Retries up to [maxRetries] times with backoff on 429/502/503/504, network/timeout jitter, or
 *    truncated replies; never swallows 401/403/429/5xx to double-send a blocking request.
 */
internal object ChatStreamSupport {
    const val DEFAULT_STREAM_IDLE_TIMEOUT_MS = 300_000L
    const val DEFAULT_MAX_RETRIES = 2
    private const val BASE_RETRY_DELAY_MS = 1_500L
    private val RETRYABLE_HTTP_CODES = setOf(429, 502, 503, 504)
    private val STREAM_UNSUPPORTED_HTTP_CODES = setOf(400, 404, 405)

    suspend fun chatStreamingWithRetry(
        client: ChatApiClient,
        messages: List<ChatMessage>,
        options: ChatOptions = ChatOptions.Default,
        idleTimeoutMs: Long = DEFAULT_STREAM_IDLE_TIMEOUT_MS,
        maxRetries: Int = DEFAULT_MAX_RETRIES,
        sleeper: suspend (Long) -> Unit = { delay(it) },
        onAttemptStart: () -> Unit = {},
        onTextDelta: (String) -> Unit = {},
        isTruncatedReply: ((String) -> Boolean)? = null
    ): String {
        val retries = maxRetries.coerceAtLeast(0)
        var forceBlocking = false
        for (attempt in 0..retries) {
            onAttemptStart()
            try {
                val reply = if (forceBlocking) {
                    client.chat(messages, options)
                } else {
                    collectOrFallback(client, messages, options, idleTimeoutMs, onTextDelta) {
                        forceBlocking = true
                    }
                }
                if (attempt < retries && isTruncatedReply?.invoke(reply) == true) {
                    sleeper(backoffMillis(attempt))
                    continue
                }
                return reply
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (attempt < retries && isRetryableError(error)) {
                    sleeper(backoffMillis(attempt))
                    continue
                }
                throw error
            }
        }
        error("Unreachable")
    }

    private suspend fun collectOrFallback(
        client: ChatApiClient,
        messages: List<ChatMessage>,
        options: ChatOptions,
        idleTimeoutMs: Long,
        onTextDelta: (String) -> Unit,
        onFallbackSelected: () -> Unit
    ): String {
        val buffer = StringBuilder()
        var streamError: Throwable? = null
        try {
            collectStreamWithIdleTimeout(
                client.chatStream(messages, emptyList(), options),
                idleTimeoutMs
            ) { delta ->
                if (delta is ChatDelta.Text && delta.text.isNotEmpty()) {
                    buffer.append(delta.text)
                    onTextDelta(delta.text)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            streamError = error
        }
        val text = buffer.toString()
        if (streamError == null && text.isNotBlank()) {
            return text
        }
        if (streamError != null && !isStreamUnsupportedOrEmptyProtocol(streamError, text)) {
            throw streamError
        }
        onFallbackSelected()
        return client.chat(messages, options)
    }

    internal fun isStreamUnsupportedOrEmptyProtocol(error: Throwable, accumulatedText: String): Boolean {
        if (accumulatedText.isNotEmpty()) return false
        return when (error) {
            is AiClientException.Unsupported -> true
            is AiClientException.Empty -> true
            is AiClientException.Malformed -> true
            is AiClientException.Http -> error.code in STREAM_UNSUPPORTED_HTTP_CODES
            else -> false
        }
    }

    internal fun isRetryableError(error: Throwable): Boolean {
        if (error is CancellationException) return false
        val code = httpStatusCodeOf(error)
        if (code != null) return code in RETRYABLE_HTTP_CODES
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < 6) {
            when (current) {
                is AiClientException.RateLimited,
                is AiClientException.Timeout,
                is AiClientException.Network,
                is StreamIdleTimeoutException,
                is SocketTimeoutException,
                is IOException -> return true
            }
            current = current.cause
            depth++
        }
        return false
    }

    private fun backoffMillis(attempt: Int): Long =
        BASE_RETRY_DELAY_MS * (1L shl attempt.coerceIn(0, 4))
}
