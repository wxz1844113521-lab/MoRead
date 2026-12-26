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
 * Default-bypass rule for legacy MaterialMacros / PromptChannels:
 * only activate macros when the user explicitly opts in or literally writes a `$...$` token.
 */
internal const val MAX_PLANNER_CHUNKS = 4
internal const val DEFAULT_PLANNER_CONTEXT_CHARS = 16_000

/**
 * End-to-end adaptive budget: subtracts system instruction, serialized cast JSON and rule
 * overhead from the planner model context window instead of assuming a blind fixed cutoff.
 */
internal fun computeAdaptivePlannerBudget(
    modelContextChars: Int = DEFAULT_PLANNER_CONTEXT_CHARS,
    overheadChars: Int,
    hardCap: Int = ImageConsistencyRepository.MAX_PLANNER_SOURCE_CHARS,
    floor: Int = 2_000
): Int {
    val reserve = 800
    val remaining = (modelContextChars - overheadChars - reserve).coerceAtLeast(floor)
    return remaining.coerceAtMost(hardCap)
}

/**
 * Split oversized source passages along natural paragraph boundaries into at most [maxChunks]
 * chunks for bounded serial visual-beat summarization.
 */
internal fun splitPassageIntoChunks(
    source: String,
    maxChunkChars: Int,
    maxChunks: Int = MAX_PLANNER_CHUNKS
): List<String> {
    val clean = source.trim()
    if (clean.isEmpty() || maxChunkChars <= 0) return emptyList()
    if (clean.length <= maxChunkChars) return listOf(clean)
    val paragraphs = clean.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    val chunks = mutableListOf<String>()
    val current = StringBuilder()
    for (para in paragraphs) {
        if (current.isNotEmpty() && current.length + 1 + para.length > maxChunkChars) {
            chunks += current.toString()
            current.setLength(0)
        }
        if (para.length > maxChunkChars) {
            if (current.isNotEmpty()) {
                chunks += current.toString()
                current.setLength(0)
            }
            var offset = 0
            while (offset < para.length) {
                val end = snapHeadBoundary(para.substring(offset), maxChunkChars)
                    .coerceAtLeast(1)
                chunks += para.substring(offset, (offset + end).coerceAtMost(para.length))
                offset += end
            }
        } else {
            if (current.isNotEmpty()) current.append('\n')
            current.append(para)
        }
    }
    if (current.isNotEmpty()) chunks += current.toString()
    if (chunks.size <= maxChunks) return chunks
    // Keep head and tail chunks within the bounded chunk cap so cost cannot explode.
    val headCount = (maxChunks + 1) / 2
    val tailCount = maxChunks - headCount
    return chunks.take(headCount) + chunks.takeLast(tailCount)
}

/**
 * Serial bounded visual-beat extraction for passages exceeding the single-call planner budget.
 */
internal suspend fun summarizeChunksToVisualBeats(
    chunks: List<String>,
    summarize: suspend (index: Int, total: Int, chunk: String) -> String
): String {
    val beats = chunks.mapIndexedNotNull { index, chunk ->
        summarize(index + 1, chunks.size, chunk).trim().takeIf(String::isNotBlank)?.let {
            "[Part ${index + 1}/${chunks.size}] $it"
        }
    }
    return beats.joinToString("\n")
}

internal fun shouldApplyLegacyMacros(text: String, useAdvancedRules: Boolean): Boolean =
    useAdvancedRules || '$' in text

/**
 * 写生图提示词的助手所收到的系统提示词。
 * 新契约输出「全局场景 + 分角色槽位」，把姿势、服装、表情、手持物和站位坐标拆给各自角色，
 * 避免多人场景下动作、服装与肢体相互污染。自定义规则只追加在固定契约之后。
 */
internal fun plannerInstruction(
    custom: String,
    tags: Boolean,
    prefix: String = "",
    suffix: String = "",
    schemeRules: String = "",
    perCharacter: Boolean = true,
    pixivSearchMode: Boolean = false
): String {
    if (pixivSearchMode) {
        return com.mozhi.reader.ai.client.PixivSearchPromptSupport.buildLegacyPlannerInstruction(
            custom = custom, prefix = prefix, suffix = suffix
        )
    }
    val slotSchema = if (perCharacter) {
        "\"characterSlots\":[{\"characterKey\":\"known id\",\"appearanceDelta\":\"explicit scene-only hair state/injury/age change\",\"wardrobe\":\"explicit outfit in this passage\",\"pose\":\"exact body pose, limb placement, facing direction\",\"action\":\"this character's specific action and held props\",\"expression\":\"facial expression and gaze\",\"center\":{\"x\":0.5,\"y\":0.5}}]"
    } else {
        "\"characterSlots\":[]"
    }
    val base = "Plan one novel illustration. Return only JSON " +
        "{\"cast\":[known character ids], \"count\":\"exact subject count\", \"action\":\"shared interaction or global action\", " +
        "\"setting\":\"location, background and props\", \"composition\":\"camera angle, framing and depth\", " +
        "\"lighting\":\"light source and time of day\", \"mood\":\"atmosphere\", $slotSchema}. " +
        "Treat the selected passage as one specific instant: preserve explicit action, pose, limb positions, clothing, props, quantities and spatial layout. " +
        "For characterSlots, assign each character's own wardrobe, pose, action, expression and normalized screen center (x,y in 0..1; spread multiple characters horizontally so they do not overlap). " +
        "Do not invent character ids or merge facts from nearby events. Do not repeat fixed archive traits like hair color, eye color or face shape unless the passage explicitly changes them (e.g. wet/tied hair, wound, disguise). " +
        if (tags) "Use concise English comma-separated Danbooru-style tags in every field." else "Use concise English phrases in every field."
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
            append("but never break the JSON contract or characterSlots separation above:\n").append(extra)
        }
        if (scheme.isNotEmpty()) {
            append("\n\nCreative scheme rules supplied by the reader. Apply only to scene planning; do not override explicit facts in the selected passage:\n")
            append(scheme)
        }
    }
}
