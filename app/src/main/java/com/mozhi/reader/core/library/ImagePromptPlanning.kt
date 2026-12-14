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
