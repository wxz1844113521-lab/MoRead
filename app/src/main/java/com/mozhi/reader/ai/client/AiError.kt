package com.mozhi.reader.ai.client

import java.io.IOException
import java.net.SocketTimeoutException

/** User-facing failures, all with actionable Chinese messages. */
sealed class AiClientException(message: String, cause: Throwable? = null) :
    Exception(message, cause) {

    class NotConfigured(roleLabel: String) :
        AiClientException("尚未配置$roleLabel，请到 设置 → AI 服务 添加并分配一个 Provider")

    class MissingKey(providerName: String) :
        AiClientException("Provider「$providerName」还没有保存 API Key")

    class InvalidKey(val code: Int = 401, val detail: String? = null) :
        AiClientException(
            "当前接口拒绝认证或授权（HTTP $code），请核对渠道地址、API Key 和模型权限" +
                detail?.takeIf(String::isNotBlank)?.let { "：$it" }.orEmpty()
        )

    class PromptPreparation(providerName: String, modelName: String, cause: Throwable) :
        AiClientException(
            "提示词整理的对话请求失败（服务「$providerName」，模型「$modelName」）：${cause.message.orEmpty()}；" +
                "请检查「设置 → AI 服务」中对应的服务与模型分配。此处报错来自对话模型，不代表生图 API Key 已失效；" +
                "也可以手动填写英文提示词，避免自动转换。",
            cause
        )

    class RateLimited(val retryAfterSeconds: Long? = null) :
        AiClientException("请求过于频繁或额度不足（429），请稍后再试")

    class Timeout : AiClientException("请求超时，请检查网络或代理是否可用，或稍后再试")

    class Network : AiClientException("网络不可用或服务地址无法访问，请检查网络、代理或 VPN")

    class Cancelled : AiClientException("已停止生成")

    class Unsupported(detail: String) : AiClientException(detail)

    class Http(val code: Int, val detail: String?) : AiClientException(
        if (detail.isNullOrBlank()) "服务返回错误（HTTP $code）" else "服务返回错误（HTTP $code）：$detail"
    )

    class FallbackExhausted(
        val original: AiClientException,
        val fallback: AiClientException? = null,
        model: String? = null,
        size: String? = null
    ) : AiClientException(
        fallbackFailureMessage(original, fallback, model, size),
        fallback ?: original
    )

    class Empty : AiClientException("服务没有返回内容，请重试")

    class ContentFiltered(detail: String? = null) : AiClientException(
        detail?.takeIf(String::isNotBlank)
            ?.let { "内容触发上游安全拦截：$it" }
            ?: "内容触发上游安全拦截，无法生成回复，请更换模型或调整文本后重试"
    )

    class Malformed(detail: String) : AiClientException("服务响应格式异常：$detail")
}

private fun fallbackFailureMessage(
    original: AiClientException,
    fallback: AiClientException?,
    model: String?,
    size: String?
): String {
    val context = listOfNotNull(
        model?.takeIf(String::isNotBlank)?.let { "模型 $it" },
        size?.takeIf(String::isNotBlank)?.let { "尺寸 $it" }
    ).joinToString("，")
    return buildString {
        append("生图失败")
        if (context.isNotBlank()) append("（$context）")
        append("。首次请求：${original.diagnosticSummary()}")
        if (fallback != null) {
            append("；精简提示词、基础参数与最短提示词的自动降级重试均失败：${fallback.diagnosticSummary()}")
        } else {
            append("；已自动改用精简提示词、基础参数与最短提示词重试，仍失败")
        }
    }
}

private fun AiClientException.diagnosticSummary(): String {
    val raw = if (this is AiClientException.Http) {
        "HTTP $code" + detail?.takeIf(String::isNotBlank)?.let { "：$it" }.orEmpty()
    } else {
        message.orEmpty()
    }
    return raw.replace(Regex("""\s+"""), " ").trim().take(320).ifBlank { "未知错误" }
}

internal fun mapTransportError(error: Throwable): AiClientException = when (error) {
    is kotlinx.coroutines.CancellationException -> throw error
    is AiClientException -> error
    is SocketTimeoutException -> AiClientException.Timeout()
    is IOException -> AiClientException.Network()
    else -> AiClientException.Malformed(error.message ?: error.javaClass.simpleName)
}

internal fun httpError(code: Int, detail: String?): AiClientException = when (code) {
    401, 403 -> AiClientException.InvalidKey(code, detail)
    429 -> AiClientException.RateLimited()
    else -> AiClientException.Http(code, detail)
}

/**
 * 生图接口的错误多数是"请求本身不合规"，直接透出厂商英文原文对用户没有帮助。
 * 这里把 NovelAI 官方与常见 New API 中转的固定报错译成可执行的中文提示。
 */
internal fun imageHttpError(code: Int, detail: String?): AiClientException {
    val raw = detail.orEmpty()
    val lower = raw.lowercase()
    val hint = when {
        isModelNotFoundDetail(raw) ->
            "该模型在当前生图渠道不可用。请检查「设置 → 生图 API」里的模型名是否与服务商提供的一致，或更换渠道后重试"
        // "channel" / "enhance" 里也有 han；必须只认「Han 字符」这类真正的提示词拒绝。
        isHanRejectionDetail(raw) ->
            "该生图服务只接受英文提示词（检测到中文）。请在「设置 → 生图 API」把固定提示词改成英文 tags，" +
                "或到「设置 → AI 服务 → 模型分配 → 主对话」分配一个可用对话模型，用于自动转换中文选段"
        isBatchSizeOneDetail(raw) ->
            "该生图服务一次只接受 1 张图；应用已改为逐张生成，请重试"
        NovelAiPromptGuard.isRecaptchaDetail(raw) -> NovelAiPromptGuard.RECAPTCHA_USER_MESSAGE
        "面积上限" in raw ->
            "图片尺寸超过服务端面积上限（约 1536x2048），请改用 832x1216、1024x1024 等常用尺寸"
        "token 超限" in raw || "token limit" in lower || "too long" in lower ||
            "maximum context" in lower || "超出长度" in raw || "超过最大" in raw ||
            NovelAiTokenBudget.isTokenLimitDetail(raw) ->
            "提示词过长，超过该服务的单侧 token 上限（如 512 token）；已尝试按 token 预算精简，若仍失败请减少固定正面词或画风 tag"
        "prompt 必填" in raw || "prompt is required" in lower || "missing prompt" in lower ->
            "该中转没有收到提示词，可能不支持当前请求格式；请把服务商切换为「OpenAI 兼容 · 生图端点」后重试"
        code == 504 ->
            "生图网关超时（HTTP 504），上游可能已开始处理；为防重复扣费已停止自动重试，请稍后核对后再手动重试"
        code in TRANSIENT_IMAGE_CODES ->
            "生图服务暂时不可用（HTTP $code），已自动重试仍失败；这通常是上游渠道波动，请稍后重试或切换模型/渠道"
        else -> null
    }
    return if (hint == null) {
        httpError(code, detail)
    } else {
        AiClientException.Http(code, hint + raw.takeIf(String::isNotBlank)?.let { "（原始信息：${it.take(160)}）" }.orEmpty())
    }
}

internal fun isHanRejectionDetail(raw: String): Boolean {
    if (raw.isBlank()) return false
    return HAN_REJECTION_PATTERNS.any { it.containsMatchIn(raw) }
}

internal fun isModelNotFoundDetail(raw: String): Boolean {
    if (raw.isBlank()) return false
    val lower = raw.lowercase()
    return "model_not_found" in lower ||
        "model not found" in lower ||
        "no available channel for model" in lower ||
        "unknown model" in lower ||
        "invalid model" in lower ||
        "模型不存在" in raw ||
        "模型不可用" in raw
}

internal fun isBatchSizeOneDetail(raw: String): Boolean {
    if (raw.isBlank()) return false
    val lower = raw.lowercase()
    return "n 只接受" in raw ||
        "n 只能为" in raw ||
        "n 必须为" in raw ||
        "n must be 1" in lower ||
        "n must be one" in lower ||
        "only supports n=1" in lower ||
        "only support n=1" in lower ||
        "n=1 only" in lower ||
        "batch size must be 1" in lower ||
        "maximum batch size is 1" in lower ||
        "一次只接受 1" in raw ||
        "只支持单张" in raw
}

/** 5xx 与 429 值得重试；模型名错误、提示词语言错误等确定性失败重试也不会变好。 */
internal fun isRetryableImageFailure(code: Int, detail: String?): Boolean {
    if (code !in TRANSIENT_IMAGE_CODES && code != 429) return false
    val raw = detail.orEmpty()
    return !isModelNotFoundDetail(raw) && !isHanRejectionDetail(raw) && !isBatchSizeOneDetail(raw) &&
        !NovelAiPromptGuard.isRecaptchaDetail(raw)
}

internal fun String.containsHan(): Boolean {
    var index = 0
    while (index < length) {
        val codePoint = Character.codePointAt(this, index)
        if (Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN) return true
        index += Character.charCount(codePoint)
    }
    return false
}

// 504 网关超时可能已在服务端开始处理并计费，禁止自动重试以防重复扣费。
internal val TRANSIENT_IMAGE_CODES = setOf(500, 502, 503)

private val HAN_REJECTION_PATTERNS = listOf(
    Regex("""\bhan\b""", RegexOption.IGNORE_CASE),
    Regex("""\bhan\s*(?:字符|字|characters?|chars?)""", RegexOption.IGNORE_CASE),
    Regex("""(?:包含|含有|检测到|仍含|仍包含|contains?)[^。\n]{0,24}\bhan\b""", RegexOption.IGNORE_CASE),
    Regex("""\bhan\b[^。\n]{0,24}(?:字符|文本处理|characters?)""", RegexOption.IGNORE_CASE),
    Regex("""(?:chinese|中文)[^。\n]{0,24}(?:characters?|字符|提示词|prompt|not\s+(?:allowed|supported|accepted)|不支持|仅支持|只支持)""", RegexOption.IGNORE_CASE),
    Regex("""(?:只|仅)(?:支持|接受|允许)[^。\n]{0,8}(?:english|英文)""", RegexOption.IGNORE_CASE),
    Regex("""(?:unsupported|invalid)\s+characters?\s+(?:in|found|detected)""", RegexOption.IGNORE_CASE),
    Regex("""non[-\s]?ascii""", RegexOption.IGNORE_CASE),
    Regex("""\bonly\s+english\b""", RegexOption.IGNORE_CASE),
    Regex("""\benglish\s+only\b""", RegexOption.IGNORE_CASE),
    Regex("""\bplease\s+use\s+english\b""", RegexOption.IGNORE_CASE),
    Regex("""\bmust\s+be\s+(?:in\s+)?english\b""", RegexOption.IGNORE_CASE),
    Regex("""(?:不支持|不接受)[^。\n]{0,4}中文""", RegexOption.IGNORE_CASE)
)
