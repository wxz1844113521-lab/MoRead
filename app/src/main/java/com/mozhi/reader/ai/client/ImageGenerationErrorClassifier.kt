package com.mozhi.reader.ai.client

import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** 生图请求失败的精细分类，用于决定是否允许自动重试以及如何提示用户。 */
enum class ImageFailureCategory {
    AUTH_FAILED,
    TRANSIENT_RETRYABLE,
    UNKNOWN_RESULT,
    REQUEST_INVALID,
    NETWORK_UNREACHABLE
}

data class ClassifiedImageError(
    val category: ImageFailureCategory,
    val httpStatus: Int?,
    val shouldRetry: Boolean,
    val maxRetries: Int,
    val userMessage: String
)

/**
 * 生图失败分类与受控退避策略。
 *
 * 关键原则：只有明确可以安全重发的失败（429/5xx、连接建立前失败）才自动重试；
 * 请求已发出但结果不明（读超时、连接中断、响应解析失败）绝不自动重发，避免重复扣费。
 */
object ImageGenerationErrorClassifier {
    const val DEFAULT_MAX_RETRIES = 2
    const val BASE_RETRY_DELAY_MILLIS = 1_000L
    private const val MAX_CAUSE_DEPTH = 10

    fun classify(throwable: Throwable?, httpStatus: Int? = null): ClassifiedImageError {
        val status = httpStatus ?: extractHttpStatus(throwable)
        if (containsRecaptchaToken(throwable)) {
            return ClassifiedImageError(
                category = ImageFailureCategory.REQUEST_INVALID,
                httpStatus = status,
                shouldRetry = false,
                maxRetries = 0,
                userMessage = NovelAiPromptGuard.RECAPTCHA_USER_MESSAGE
            )
        }
        if (status != null) return fromHttpStatus(status)

        if (throwable != null) {
            when (throwable) {
                is AiClientException.MissingKey, is AiClientException.NotConfigured -> return ClassifiedImageError(
                    category = ImageFailureCategory.AUTH_FAILED,
                    httpStatus = null,
                    shouldRetry = false,
                    maxRetries = 0,
                    userMessage = "尚未配置有效的生图 API Key，请到「设置 → 生图 API」填写后再试。"
                )
                is AiClientException.ContentFiltered, is AiClientException.Unsupported -> return ClassifiedImageError(
                    category = ImageFailureCategory.REQUEST_INVALID,
                    httpStatus = null,
                    shouldRetry = false,
                    maxRetries = 0,
                    userMessage = throwable.message?.takeIf(String::isNotBlank)
                        ?: "请求参数或提示词格式不正确，请调整后重试。"
                )
                is AiClientException.Empty, is AiClientException.Malformed -> return unknownResult()
            }
        }

        var timeout: Throwable? = null
        var unreachable: Throwable? = null
        var current = throwable
        var depth = 0
        while (current != null && depth < MAX_CAUSE_DEPTH) {
            when (current) {
                is SocketTimeoutException, is TimeoutException -> if (timeout == null) timeout = current
                is AiClientException.Timeout -> if (timeout == null) timeout = current
                is UnknownHostException, is ConnectException -> if (unreachable == null) unreachable = current
                is AiClientException.Network -> if (unreachable == null) unreachable = current
            }
            current = current.cause
            depth++
        }
        if (timeout != null) return unknownResult()
        if (unreachable != null) return ClassifiedImageError(
            category = ImageFailureCategory.NETWORK_UNREACHABLE,
            httpStatus = null,
            shouldRetry = true,
            maxRetries = DEFAULT_MAX_RETRIES,
            userMessage = "无法连接生图服务（网络不可达或连接被拒绝），请检查网络、代理或服务地址后重试。"
        )
        // 未知异常可能发生在请求发送之后，按结果未知处理，绝不自动重发。
        return unknownResult()
    }

    /** 仅根据 HTTP 状态码分类，便于下载/响应层在拿到状态码时直接复用。 */
    fun classifyHttpStatus(httpStatus: Int): ClassifiedImageError = fromHttpStatus(httpStatus)

    /**
     * 受控重试执行器：最多重试 [maxRetries] 次，且不超过分类结果允许的次数；
     * 采用指数退避（1s、2s、4s…），通过可注入的 [delayFn] 方便零耗时单测。
     * 重试耗尽后抛出最后一次原始异常。
     */
    suspend fun <T> executeWithPolicy(
        maxRetries: Int = DEFAULT_MAX_RETRIES,
        delayFn: (suspend (Long) -> Unit)? = null,
        block: suspend () -> T
    ): T {
        val allowedRetries = maxRetries.coerceAtLeast(0)
        var retriesUsed = 0
        while (true) {
            try {
                return block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                val classified = classify(error)
                val retryCap = minOf(allowedRetries, classified.maxRetries)
                if (!classified.shouldRetry || retriesUsed >= retryCap) throw error
                val delayMillis = BASE_RETRY_DELAY_MILLIS shl retriesUsed
                retriesUsed++
                if (delayFn != null) delayFn(delayMillis) else delay(delayMillis)
            }
        }
    }

    private fun containsRecaptchaToken(throwable: Throwable?): Boolean {
        var current = throwable
        var depth = 0
        while (current != null && depth < MAX_CAUSE_DEPTH) {
            if (NovelAiPromptGuard.isRecaptchaDetail(current.message.orEmpty())) return true
            current = current.cause
            depth++
        }
        return false
    }

    private fun extractHttpStatus(throwable: Throwable?): Int? {
        var current = throwable
        var depth = 0
        while (current != null && depth < MAX_CAUSE_DEPTH) {
            val status = when (current) {
                is AiClientException.InvalidKey -> current.code
                is AiClientException.Http -> current.code
                is AiClientException.RateLimited -> 429
                else -> null
            }
            if (status != null) return status
            current = current.cause
            depth++
        }
        return null
    }

    private fun fromHttpStatus(status: Int): ClassifiedImageError = when (status) {
        401, 403 -> ClassifiedImageError(
            category = ImageFailureCategory.AUTH_FAILED,
            httpStatus = status,
            shouldRetry = false,
            maxRetries = 0,
            userMessage = "生图 API Key 无效或权限不足（HTTP $status），请到「设置 → 生图 API」核对 API Key 与模型权限。"
        )
        429, 500, 502, 503, 504 -> ClassifiedImageError(
            category = ImageFailureCategory.TRANSIENT_RETRYABLE,
            httpStatus = status,
            shouldRetry = true,
            maxRetries = DEFAULT_MAX_RETRIES,
            userMessage = "生图服务暂时不可用或请求过于频繁（HTTP $status），将采用指数退避重试（最多 $DEFAULT_MAX_RETRIES 次）；若仍失败请稍后再试。"
        )
        400, 422 -> ClassifiedImageError(
            category = ImageFailureCategory.REQUEST_INVALID,
            httpStatus = status,
            shouldRetry = false,
            maxRetries = 0,
            userMessage = "生图请求参数或提示词格式不正确（HTTP $status），请检查模型参数、图片尺寸与提示词后重试。"
        )
        408 -> ClassifiedImageError(
            category = ImageFailureCategory.UNKNOWN_RESULT,
            httpStatus = status,
            shouldRetry = false,
            maxRetries = 0,
            userMessage = UNKNOWN_RESULT_MESSAGE
        )
        in 400..499 -> ClassifiedImageError(
            category = ImageFailureCategory.REQUEST_INVALID,
            httpStatus = status,
            shouldRetry = false,
            maxRetries = 0,
            userMessage = "生图请求被服务拒绝（HTTP $status），请检查接口地址、模型与请求参数后重试。"
        )
        else -> ClassifiedImageError(
            category = ImageFailureCategory.REQUEST_INVALID,
            httpStatus = status,
            shouldRetry = false,
            maxRetries = 0,
            userMessage = "生图服务返回了无法自动恢复的错误（HTTP $status），请检查接口配置或稍后手动重试。"
        )
    }

    private fun unknownResult(): ClassifiedImageError = ClassifiedImageError(
        category = ImageFailureCategory.UNKNOWN_RESULT,
        httpStatus = null,
        shouldRetry = false,
        maxRetries = 0,
        userMessage = UNKNOWN_RESULT_MESSAGE
    )

    private const val UNKNOWN_RESULT_MESSAGE =
        "生图请求已发出但未收到确定结果（超时或连接中断），为避免重复扣费不会自动重发；请先核对是否已生成，再决定是否手动重试。"
}