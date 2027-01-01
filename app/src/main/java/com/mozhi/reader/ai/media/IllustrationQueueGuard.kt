package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.AiClientException
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
enum class ImageBatchErrorKind {
    AUTH,
    CONTENT_FILTER,
    RATE_LIMIT,
    BUDGET_EXCEEDED,
    NETWORK_OR_SERVER
}

@Serializable
data class IllustrationQueueGuardState(
    val bookId: Long,
    val consecutiveFailures: Int = 0,
    val pausedForReview: Boolean = false,
    val circuitTripped: Boolean = false,
    val lastErrorKind: ImageBatchErrorKind? = null,
    val lastErrorMessage: String = ""
)

/**
 * Persists per-book batch trial/circuit-breaker state so consecutive failures survive
 * process restarts instead of silently resuming a broken/expensive batch.
 */
class IllustrationQueueGuardStore(private val dir: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun fileFor(bookId: Long): File = File(dir, "queue-guard-$bookId.json")

    fun load(bookId: Long): IllustrationQueueGuardState = runCatching {
        val file = fileFor(bookId)
        if (!file.isFile) return@runCatching IllustrationQueueGuardState(bookId)
        json.decodeFromString<IllustrationQueueGuardState>(file.readText())
    }.getOrElse { IllustrationQueueGuardState(bookId) }

    fun save(state: IllustrationQueueGuardState) {
        runCatching {
            dir.mkdirs()
            val file = fileFor(state.bookId)
            val tmp = File(dir, "queue-guard-${state.bookId}.tmp")
            tmp.writeText(json.encodeToString(state))
            tmp.renameTo(file)
        }
    }

    fun clear(bookId: Long) {
        runCatching { fileFor(bookId).delete() }
    }

    companion object {
        const val DEFAULT_CIRCUIT_THRESHOLD = 3
        const val DEFAULT_TRIAL_LIMIT = 2

        fun classifyError(error: Throwable): ImageBatchErrorKind {
            if (error is AiClientException.ContentFiltered) return ImageBatchErrorKind.CONTENT_FILTER
            if (error is AiClientException.InvalidKey) return ImageBatchErrorKind.AUTH
            if (error is AiClientException.Http) {
                return when (error.code) {
                    401, 403 -> ImageBatchErrorKind.AUTH
                    402 -> ImageBatchErrorKind.BUDGET_EXCEEDED
                    429 -> ImageBatchErrorKind.RATE_LIMIT
                    else -> ImageBatchErrorKind.NETWORK_OR_SERVER
                }
            }
            val msg = error.message.orEmpty().lowercase()
            return when {
                "401" in msg || "403" in msg || "unauthorized" in msg || "api key" in msg || "密钥" in msg ->
                    ImageBatchErrorKind.AUTH
                "content_filter" in msg || "safety" in msg || "安全拦截" in msg || "敏感" in msg ->
                    ImageBatchErrorKind.CONTENT_FILTER
                "429" in msg || "rate limit" in msg || "限流" in msg ->
                    ImageBatchErrorKind.RATE_LIMIT
                "预算" in msg || "budget" in msg || "余额" in msg || "额度" in msg ||
                    "quota" in msg || "credit" in msg || "insufficient" in msg || "anlas" in msg ->
                    ImageBatchErrorKind.BUDGET_EXCEEDED
                else -> ImageBatchErrorKind.NETWORK_OR_SERVER
            }
        }
    }
}
