package com.mozhi.reader.ai.client

/**
 * Friendly diagnostics for text-model replies that were expected to be JSON but
 * arrived as plain text or HTML (for example an async proxy returning a queue notice).
 *
 * Raw provider output is collapsed and bounded so the user sees a concise summary
 * instead of a Kotlin Serialization stack trace.
 */
object LlmJsonResponseDiagnostics {
    const val MAX_SNIPPET_CHARS = 80

    enum class Kind {
        EMPTY,
        HTML_PAGE,
        MALFORMED_JSON,
        NON_JSON_STATUS
    }

    data class Diagnosis(
        val kind: Kind,
        val userMessage: String,
        val rawSnippet: String
    )

    fun diagnose(raw: String): Diagnosis {
        val kind = classify(raw)
        val snippet = snippet(raw)
        val message = when (kind) {
            Kind.EMPTY -> "当前文本模型接口返回了空内容，无法自动解析。请重试，或在 AI 服务设置中检查模型通道配置。"
            Kind.HTML_PAGE -> "当前文本模型接口返回了 HTML 错误页而非 JSON，无法自动解析。" +
                "建议检查接口地址或代理网关，或在 AI 服务设置中切换为同步直出结果的模型通道。原始返回摘要：$snippet"
            Kind.MALFORMED_JSON -> "当前文本模型接口返回的 JSON 不完整或格式异常，无法自动解析。" +
                "建议重试，或在 AI 服务设置中切换为同步直出结果的模型通道。原始返回摘要：$snippet"
            Kind.NON_JSON_STATUS -> "当前文本模型接口返回了非 JSON 状态消息（例如代理排队/并发提示），无法自动解析。" +
                "建议在 AI 服务设置中切换为同步直出结果的模型通道。原始返回摘要：$snippet"
        }
        return Diagnosis(kind, message, snippet)
    }

    fun classify(raw: String): Kind {
        val trimmed = raw.trim()
        return when {
            trimmed.isEmpty() -> Kind.EMPTY
            looksLikeHtml(trimmed) -> Kind.HTML_PAGE
            trimmed.startsWith("{") || trimmed.startsWith("[") -> Kind.MALFORMED_JSON
            else -> Kind.NON_JSON_STATUS
        }
    }

    fun snippet(raw: String, maxChars: Int = MAX_SNIPPET_CHARS): String {
        require(maxChars >= 1) { "maxChars must be positive" }
        val collapsed = raw.trim().replace(WHITESPACE, " ")
        if (collapsed.length <= maxChars) return collapsed
        return collapsed.take(maxChars - 1).trimEnd() + "…"
    }

    private fun looksLikeHtml(text: String): Boolean {
        val lower = text.lowercase()
        if (lower.startsWith("<!doctype html") || lower.startsWith("<html")) return true
        if (!lower.startsWith("<")) return false
        return HTML_TAGS.any { it in lower }
    }

    private val WHITESPACE = Regex("\\s+")
    private val HTML_TAGS = listOf("<head", "<body", "<title", "<div", "<p>", "<p ", "</")
}