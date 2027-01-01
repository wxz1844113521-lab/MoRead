package com.mozhi.reader.ai.client

import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Shared HTTP execution and parameter parity helpers for non-NovelAI image generation clients.
 * Retries only safe pre-billing transient statuses (429/500/502/503), never 504 or timeouts.
 */
internal object ImageHttpRetrySupport {
    private const val DEFAULT_MAX_ATTEMPTS = 3

    fun requireNoUnsupportedMask(request: ImageRequest, providerLabel: String) {
        if (request.mask != null && request.mask.isNotEmpty()) {
            throw AiClientException.Unsupported("$providerLabel 当前不支持局部重绘蒙版，请切换到支持蒙版的方案。")
        }
    }

    suspend fun executeImageWithRetry(
        httpClient: OkHttpClient,
        request: Request,
        errorMapper: (Int, String?) -> AiClientException = ::imageHttpError,
        maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
        fastFailOnRateLimit: Boolean = false,
        waitBeforeRetry: suspend (Long) -> Unit = { delay(it) }
    ): String = withContext(Dispatchers.IO) {
        var lastError: AiClientException? = null
        val limit = maxAttempts.coerceIn(1, 5)
        for (attempt in 1..limit) {
            currentCoroutineContext().ensureActive()
            val response = try {
                httpClient.newCall(request).execute()
            } catch (error: Throwable) {
                throw mapTransportError(error)
            }
            var waitMs = 0L
            response.use { res ->
                val body = res.body.string()
                if (res.isSuccessful) return@withContext body
                val detail = extractErrorMessage(body)
                val mapped = errorMapper(res.code, detail)
                val retryAfterSec = res.header("Retry-After")?.trim()?.toLongOrNull()
                if (res.code == 429 && fastFailOnRateLimit) {
                    throw AiClientException.RateLimited(retryAfterSec)
                }
                val retryable = res.code != 504 && isRetryableImageFailure(res.code, detail)
                if (!retryable || attempt >= limit) throw mapped
                lastError = mapped
                waitMs = retryDelayMillis(attempt, retryAfterSec, res.code)
            }
            waitBeforeRetry(waitMs)
        }
        throw lastError ?: AiClientException.Empty()
    }

    private fun retryDelayMillis(attempt: Int, retryAfterSeconds: Long?, httpStatus: Int): Long {
        if (retryAfterSeconds != null) return retryAfterSeconds.coerceIn(1L, 15L) * 1_000L
        val mult = (1L shl (attempt - 1)).coerceAtMost(8L)
        val base = if (httpStatus in 500..599) 1_600L * mult else 800L * mult
        return base + Random.nextLong(0L, base / 2 + 1L)
    }

    /**
     * Maps arbitrary `WxH` sizes (such as NovelAI's `832x1216`) onto the nearest valid size for
     * official OpenAI image models; third-party relay models keep their original size unchanged.
     */
    fun mapSizeForOpenAiModel(modelName: String, requestedSize: String?): String? {
        val raw = requestedSize?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val model = modelName.trim().lowercase()
        val match = Regex("""^(\d{2,5})\s*[xX×]\s*(\d{2,5})$""").matchEntire(raw) ?: return raw
        val w = match.groupValues[1].toIntOrNull()?.takeIf { it > 0 } ?: return raw
        val h = match.groupValues[2].toIntOrNull()?.takeIf { it > 0 } ?: return raw
        return when {
            model.startsWith("gpt-image-") -> when {
                w > h -> "1536x1024"
                h > w -> "1024x1536"
                else -> "1024x1024"
            }
            model == "dall-e-3" -> when {
                w > h -> "1792x1024"
                h > w -> "1024x1792"
                else -> "1024x1024"
            }
            model == "dall-e-2" -> when {
                maxOf(w, h) <= 256 -> "256x256"
                maxOf(w, h) <= 512 -> "512x512"
                else -> "1024x1024"
            }
            else -> raw
        }
    }
}
