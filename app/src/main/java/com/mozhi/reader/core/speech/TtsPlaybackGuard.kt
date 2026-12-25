package com.mozhi.reader.core.speech

import com.mozhi.reader.ai.client.AiClientException
import java.io.File

/** 下一句跳转目标；[skipChapterTitle] 为 true 时即使偏移为 0 也不再重念章标题。 */
data class NextSentenceSeek(
    val chapterIndex: Int,
    val charOffset: Int,
    val skipChapterTitle: Boolean = false
)

/**
 * 听书与有声书制作共用的纯策略守卫：
 * - 区分可重试故障与确定性配置/权限错误，防止无效重试刷爆额度；
 * - 对 429 限流尊重 Retry-After 并设置退避上限；
 * - 拦截 0 字节损坏音频，避免整章永久卡死；
 * - 保护 UTF-16 代理对不被分片截断。
 */
object TtsPlaybackGuard {
    private const val MAX_RETRY_DELAY_MS = 15_000L
    private const val MIN_RATE_LIMIT_DELAY_MS = 1_000L

    fun isRetryableTtsError(error: Throwable): Boolean = when (error) {
        is AiClientException.NotConfigured,
        is AiClientException.MissingKey,
        is AiClientException.InvalidKey,
        is AiClientException.Unsupported,
        is AiClientException.ContentFiltered,
        is AiClientException.Cancelled -> false
        is AiClientException.Http -> error.code == 408 || error.code == 429 || error.code in 500..599
        is IllegalArgumentException -> false
        else -> true
    }

    fun retryDelayMillis(error: Throwable, attempt: Int, baseDelayMs: Long): Long {
        val safeAttempt = attempt.coerceIn(0, 5)
        val exp = (baseDelayMs.coerceIn(100L, MAX_RETRY_DELAY_MS) shl safeAttempt).coerceAtMost(MAX_RETRY_DELAY_MS)
        if (error is AiClientException.RateLimited) {
            val serverWait = error.retryAfterSeconds?.takeIf { it > 0L }?.times(1_000L)
            return (serverWait ?: maxOf(exp, MIN_RATE_LIMIT_DELAY_MS)).coerceIn(MIN_RATE_LIMIT_DELAY_MS, MAX_RETRY_DELAY_MS)
        }
        return exp
    }

    fun isPlayableAudioFile(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val file = File(path)
        return file.isFile && file.length() > 0L
    }

    fun resolveNextSentenceSeek(
        chapterIndex: Int,
        sentenceStart: Int,
        sentenceEnd: Int,
        isChapterTitle: Boolean,
        spans: List<SentenceSpan>
    ): NextSentenceSeek {
        val onTitle = isChapterTitle || (sentenceStart == 0 && sentenceEnd == 0)
        if (onTitle) {
            val first = spans.firstOrNull()
            return if (first != null) {
                NextSentenceSeek(chapterIndex, first.start, skipChapterTitle = true)
            } else {
                NextSentenceSeek(chapterIndex + 1, 0, skipChapterTitle = false)
            }
        }
        return NextSentenceSeek(chapterIndex, sentenceEnd, skipChapterTitle = true)
    }

    /** 按 UTF-16 长度上限切分文本，避免在 Emoji / 生僻字代理对中间腰斩。 */
    fun chunkPreservingSurrogates(text: String, maxUnits: Int): List<String> {
        require(maxUnits > 0) { "maxUnits 必须大于 0" }
        if (text.isEmpty()) return emptyList()
        val result = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            var end = (start + maxUnits).coerceAtMost(text.length)
            if (end < text.length && end > start + 1 &&
                text[end - 1].isHighSurrogate() && text[end].isLowSurrogate()
            ) {
                end--
            }
            if (end <= start) end = (start + 1).coerceAtMost(text.length)
            result += text.substring(start, end)
            start = end
        }
        return result
    }
}
