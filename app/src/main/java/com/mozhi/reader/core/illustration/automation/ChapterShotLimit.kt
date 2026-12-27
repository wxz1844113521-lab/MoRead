package com.mozhi.reader.core.illustration.automation

import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.ai.stpreset.StPresetTemplateEngine

private val ST_SHOT_LIMIT_PRIORITY_KEYS = listOf(
    "默认单章张数",
    "单章张数",
    "单章生图数量",
    "生图数量",
    "每章张数",
    "每章生图数量",
    "单章出图数",
    "出图数量",
    "插图数量",
    "单章插图数",
    "每章插图数",
    "默认张数",
    "每章出图数",
    "单章配图数",
    "配图数量",
    "max_shots",
    "shot_count",
    "image_count",
    "shots_per_chapter"
)

private val ST_SHOT_LIMIT_FALLBACK_EXCLUDE = listOf(
    "彩蛋", "高潮", "最小", "下限", "保底", "历史", "累计", "已", "剩余", "偏移", "步", "候选", "重试", "页", "格"
)

private val POSITIVE_SHOT_VALUE_REGEX = Regex("""^\s*(\d{1,2})\s*张?\s*$""")

/**
 * Resolves the unified per-chapter shot cap.
 * A null result keeps the caller's native unlimited behavior.
 */
fun resolveChapterShotLimit(
    maxShotsPerChapter: Int,
    chapterLength: Int,
    fallbackPolicy: IllustrationAutomationPolicy
): Int? = when {
    maxShotsPerChapter == -1 -> null
    maxShotsPerChapter > 0 -> maxShotsPerChapter.coerceIn(1, 20)
    else -> when (fallbackPolicy.density) {
        IllustrationDensity.MINIMAL -> 2
        IllustrationDensity.STANDARD -> 4
        IllustrationDensity.RICH -> 8
        IllustrationDensity.COMIC -> 10
        IllustrationDensity.ADAPTIVE -> (chapterLength.coerceAtLeast(0) / 1200).coerceIn(2, 5)
        IllustrationDensity.CUSTOM -> fallbackPolicy.customImageCount.coerceIn(1, 20)
    }
}

/**
 * 从当前启用的 ST 预设读取生效的单章张数变量（`variableOverrides` 优先覆盖 `setvar` 默认值）。
 * 仅返回有效正整数（钳位至 1..20）；未声明或非正数时返回 null。
 */
fun resolveStPresetShotLimit(doc: StPresetDocument?): Int? {
    if (doc == null) return null
    val effectiveVars = LinkedHashMap<String, String>()
    StPresetTemplateEngine.collectSetVars(doc).forEach { def ->
        val k = def.key.trim()
        if (k.isNotEmpty() && k !in effectiveVars) effectiveVars[k] = def.value.trim()
    }
    doc.variableOverrides.forEach { (rawKey, rawValue) ->
        val k = rawKey.trim()
        val v = rawValue.trim()
        if (k.isNotEmpty() && v.isNotEmpty()) effectiveVars[k] = v
    }
    if (effectiveVars.isEmpty()) return null

    fun parsePositive(raw: String?): Int? {
        val trimmed = raw?.trim().orEmpty()
        val num = POSITIVE_SHOT_VALUE_REGEX.matchEntire(trimmed)?.groupValues?.get(1)?.toIntOrNull()
        return num?.takeIf { it > 0 }?.coerceIn(1, 20)
    }

    for (priorityKey in ST_SHOT_LIMIT_PRIORITY_KEYS) {
        val hit = effectiveVars.entries.firstOrNull { it.key.equals(priorityKey, ignoreCase = true) }
        val parsed = parsePositive(hit?.value)
        if (parsed != null) return parsed
    }

    for ((key, value) in effectiveVars) {
        val looksLikeShotCount = key.contains("张数") || key.contains("图数") ||
            key.contains("插图数") || key.contains("生图数")
        if (!looksLikeShotCount) continue
        if (ST_SHOT_LIMIT_FALLBACK_EXCLUDE.any { key.contains(it) }) continue
        val parsed = parsePositive(value)
        if (parsed != null) return parsed
    }
    return null
}

/** 预设张数与全局上限取更严格的最小值；任一方为无限制（null）时采用另一方。 */
fun combineChapterShotLimits(globalLimit: Int?, presetLimit: Int?): Int? = when {
    globalLimit != null && presetLimit != null -> minOf(globalLimit, presetLimit)
    globalLimit != null -> globalLimit
    else -> presetLimit
}

/** ST 多图导演章节硬上限：合并全局单章上限与当前 ST 预设张数变量（取严）。 */
fun resolveEffectiveStChapterShotLimit(
    maxShotsPerChapter: Int,
    chapterLength: Int,
    fallbackPolicy: IllustrationAutomationPolicy,
    stPreset: StPresetDocument?
): Int? = combineChapterShotLimits(
    globalLimit = resolveChapterShotLimit(maxShotsPerChapter, chapterLength, fallbackPolicy),
    presetLimit = resolveStPresetShotLimit(stPreset)
)
