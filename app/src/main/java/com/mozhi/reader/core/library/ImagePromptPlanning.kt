package com.mozhi.reader.core.library

import com.mozhi.reader.ai.media.StyleSpec

internal fun validateImageStyle(style: StyleSpec) {
    require(style.referenceIds.size <= 3 && style.natural.length <= 8_000 && style.tags.length <= 8_000 &&
        style.planningInstruction.length <= 8_000 && style.fixedPositive.length <= 12_000 &&
        style.negative.length <= 12_000 && style.conversionInstruction.length <= 8_000 && style.legacySystemInstruction.length <= 8_000)
    require(style.seed == null || style.seed in 0..0xffffffffL)
}

internal fun requireImagePromptWithinBudget(label: String, value: String, maxChars: Int?, estimated: Boolean) {
    if (maxChars == null) return
    val suffix = if (estimated) "（按 token 限制换算的保守字符预检值）" else ""
    require(value.length <= maxChars) {
        "$label ${value.length} 字符，超过当前后端 $maxChars 字符预算$suffix；提示词未截断，也未发送生图请求，请手动压缩后重试。"
    }
}

internal fun validatePlannerSourceBudget(source: String, sourceLabel: String = "选段展开后") {
    require(source.length <= ImageConsistencyRepository.MAX_PLANNER_SOURCE_CHARS) {
        "${sourceLabel}为 ${source.length} 字符，超过当前场景整理输入预算 " +
            "${ImageConsistencyRepository.MAX_PLANNER_SOURCE_CHARS}。提示词未截断，也未调用生图服务；请缩小范围后重试。"
    }
}

/**
 * 实际送入场景整理的文本窗口。超预算时保留开头与结尾的完整自然段，并把省略的中间范围显式记录，
 * 让用户在收费生图前知道规划覆盖了多少原文，而不是悄悄丢掉结尾。
 */
data class PromptSourceWindow(
    val originalLength: Int,
    val plannerInput: String,
    val plannerInputLength: Int,
    val coveredChars: Int,
    val uncoveredChars: Int,
    val paragraphCount: Int,
    val compressed: Boolean,
    val omittedMiddle: Boolean
)

/**
 * 计算场景整理的输入窗口：
 * - 预算内：原样使用全文；
 * - 超预算：按自然段边界保留开头与结尾，中间以省略标记衔接，并返回覆盖/未覆盖字符数。
 *
 * 这是有界上下文，不是无人知情的静默截尾，也不做自动多块 Map-Reduce。
 */
internal fun windowPromptSource(source: String, maxChars: Int): PromptSourceWindow {
    val length = source.length
    if (maxChars <= 0 || length <= maxChars) {
        return PromptSourceWindow(length, source, length, length, 0,
            source.countNaturalParagraphs(), false, false)
    }
    // 预留省略标记的空间，保证最终窗口不超过预算。
    val markerReserve = 32
    val budget = (maxChars - markerReserve).coerceAtLeast(1)
    val headBudget = budget * 3 / 5
    val tailBudget = budget - headBudget
    val headEnd = snapHeadBoundary(source, headBudget)
    val tailStart = snapTailBoundary(source, length - tailBudget).coerceIn(headEnd, length)
    val omitted = tailStart - headEnd
    val head = source.substring(0, headEnd)
    val tail = source.substring(tailStart)
    val marker = "…"
    val text = if (omitted > 0) "$head$marker$tail" else source.substring(0, (headEnd + (length - tailStart)).coerceAtMost(length))
    val covered = headEnd + (length - tailStart)
    val paragraphs = head.countNaturalParagraphs() + tail.countNaturalParagraphs()
    return PromptSourceWindow(length, text, text.length, covered, length - covered,
        paragraphs.coerceAtLeast(1), true, omitted > 0)
}

private fun String.countNaturalParagraphs(): Int {
    if (isBlank()) return 0
    return split('\n').count { it.isNotBlank() }.coerceAtLeast(1)
}

private fun snapHeadBoundary(source: String, limit: Int): Int {
    if (limit >= source.length) return source.length
    if (limit <= 0) return 0
    val floor = limit / 2
    for (i in limit downTo floor) if (source[i - 1] == '\n') return i
    for (i in limit downTo floor) if (isSentenceEnd(source[i - 1])) return i
    return limit
}

private fun snapTailBoundary(source: String, limit: Int): Int {
    if (limit <= 0) return 0
    if (limit >= source.length) return source.length
    val ceiling = (limit + (source.length - limit) / 2).coerceAtMost(source.length)
    for (i in limit..ceiling) if (i > 0 && source[i - 1] == '\n') return i
    for (i in limit..ceiling) if (i > 0 && isSentenceEnd(source[i - 1])) return i
    return limit
}

private fun isSentenceEnd(c: Char): Boolean =
    c == '。' || c == '！' || c == '？' || c == '.' || c == '!' || c == '?'

internal val unresolvedMacroToken = Regex("""\$[^\r\n$]*-[^\r\n$]*\$""")

fun randomImageSeed(): Long = kotlin.random.Random.nextLong(0, 0x100000000L)

/**
 * 写生图提示词的助手所收到的系统提示词。
 * 自定义内容只追加在固定的 JSON 契约与「外貌由代码拼装」规则之后，避免读者改坏解析。
 */
internal fun plannerInstruction(custom: String, tags: Boolean, prefix: String = "", suffix: String = "",
    schemeRules: String = ""): String {
    val base = "Plan one novel illustration. Return only JSON {cast:[known character ids], action, wardrobe, setting, composition, lighting, mood}. " +
        "Only describe actions, current outfit when explicit in the selected passage, location, props, subject counts, camera, light and mood. " +
        "Do not describe hair, eyes, face, body or age; fixed appearance cards are added by code. " +
        "Treat the selected passage as one specific instant: preserve its explicit current action, pose, clothing, location, props and quantities. " +
        "Do not merge facts from nearby events, infer future plot or invent character ids. " +
        if (tags) "Use concise English comma-separated tags in each scene field." else "Use concise English scene fields."
    val head = prefix.trim()
    val tail = suffix.trim()
    val extra = custom.trim().take(6_000)
    val scheme = schemeRules.trim().take(6_000)
    return buildString {
        if (head.isNotEmpty()) append(head).append("\n\n")
        append(base)
        if (tail.isNotEmpty()) append("\n\n").append(tail)
        if (extra.isNotEmpty()) {
            append("\n\nAdditional direction from the reader. Follow it for framing, mood and what to keep or drop, ")
            append("but never break the JSON contract or the fixed-appearance rule above:\n").append(extra)
        }
        if (scheme.isNotEmpty()) {
            append("\n\nCreative scheme rules supplied by the reader. Apply only to scene planning; do not override explicit facts in the selected passage:\n")
            append(scheme)
        }
    }
}
