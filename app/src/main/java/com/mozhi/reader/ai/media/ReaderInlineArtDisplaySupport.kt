package com.mozhi.reader.ai.media

import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.composeStylePrompt

/**
 * Display-oriented helpers for inline art editing:
 * - detecting short/title-only persisted Chinese summaries;
 * - stripping locked style prefixes, artist tags, and quality tags before translating to Chinese;
 * - building incremental Chinese-to-English delta-sync instructions.
 */
internal object ReaderInlineArtDisplaySupport {
    private val WEIGHT_BLOCK_CAPTURE = Regex("""^(-?\d+(?:\.\d+)?)\s*::\s*([\s\S]*?)\s*::$""")
    private val DISPLAY_QUALITY_TAGS = setOf(
        "masterpiece", "best quality", "amazing quality", "very aesthetic", "absurdres", "highres",
        "8k", "4k", "ultra detailed", "ultra-detailed", "high resolution", "extremely detailed",
        "incredibly absurdres", "best illustration", "high quality", "no text", "newest",
        "score_9", "score_8_up", "score_7_up", "source_anime", "good quality"
    )

    fun isChineseSummaryTooShort(summary: String, rawEnglishPrompt: String): Boolean {
        val clean = summary.trim()
        if (clean.isEmpty()) return true
        val hanCount = clean.count { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }
        if (hanCount == 0) return true
        val enLen = rawEnglishPrompt.trim().length
        return (hanCount <= 6 && enLen > 20) || (hanCount < 12 && enLen >= 60)
    }

    fun stripLockedStylePrefixForDisplay(
        positive: String,
        art: IllustrationEntity,
        activeBookStyle: StylePreset?,
        splitTokens: (String) -> List<String>
    ): String {
        val clean = positive.trim()
        if (clean.isEmpty()) return ""
        val decoded = ImageRecipeCodec.decode(art.recipeJson)
        val defaultStyle = StyleSpec()
        val hasExplicitRecipeStyle = decoded != null && (
            decoded.style.presetId != defaultStyle.presetId ||
                decoded.style.tags != defaultStyle.tags ||
                decoded.style.fixedPositive.isNotBlank() ||
                decoded.lockedStylePositive.isNotBlank()
            )
        val styleSources = buildList {
            decoded?.lockedStylePositive?.trim()?.takeIf(String::isNotBlank)?.let(::add)
            decoded?.style?.fixedPositive?.trim()?.takeIf(String::isNotBlank)?.let(::add)
            if (hasExplicitRecipeStyle) {
                decoded?.style?.tags?.trim()?.takeIf(String::isNotBlank)?.let(::add)
            }
            activeBookStyle?.let(::composeStylePrompt)?.trim()?.takeIf(String::isNotBlank)?.let(::add)
        }
        val lockedFullKeys = HashSet<String>()
        val lockedPlainKeys = HashSet<String>()
        for (chunk in styleSources) {
            for (token in splitTokens(chunk).map(String::trim).filter(String::isNotEmpty)) {
                lockedFullKeys += ImagePromptQuality.canonicalTagKey(token)
                val inner = WEIGHT_BLOCK_CAPTURE.matchEntire(token)?.groupValues?.get(2) ?: token
                inner.split(',', '，', '\n').map(String::trim).filter(String::isNotEmpty).forEach { part ->
                    lockedPlainKeys += normalizeForDisplayStrip(part)
                }
            }
        }
        val kept = mutableListOf<String>()
        for (raw in splitTokens(clean).map(String::trim).filter(String::isNotEmpty)) {
            if (ImagePromptQuality.canonicalTagKey(raw) in lockedFullKeys) continue
            val weightMatch = WEIGHT_BLOCK_CAPTURE.matchEntire(raw)
            if (weightMatch != null) {
                val innerParts = weightMatch.groupValues[2]
                    .split(',', '，', '\n').map(String::trim).filter(String::isNotEmpty)
                val remainingInner = innerParts.filterNot { isStyleOrQualityTag(it, lockedPlainKeys) }
                if (remainingInner.isEmpty()) continue
                kept += if (remainingInner.size == innerParts.size) raw else remainingInner.joinToString(", ")
            } else if (!isStyleOrQualityTag(raw, lockedPlainKeys)) {
                kept += raw
            }
        }
        return kept.joinToString(", ").ifBlank { clean }
    }

    fun buildChineseDeltaSyncAdvice(originalChinese: String, editedChinese: String): String = buildString {
        appendLine("【增量局部同步模式】")
        appendLine("请严格对照 Current prompt（原英文提示词）与下面修改前/后的中文画面描述，只翻译并替换用户实际改动、新增或删除的画面内容。")
        appendLine("硬性要求：")
        appendLine("1. 所有未改动的人物外貌、服装、道具、景别、光影、画风词、artist 标签与权重块（如 1.2::...::）必须原封不动保留。")
        appendLine("2. 严禁丢弃细节或整段重写。")
        appendLine("3. 只输出更新后的完整英文提示词（遵循系统要求的格式，不加解释）。")
        appendLine("修改前中文描述：${originalChinese.trim()}")
        append("修改后中文描述：${editedChinese.trim()}")
    }

    private fun isStyleOrQualityTag(token: String, lockedPlainKeys: Set<String>): Boolean {
        val norm = normalizeForDisplayStrip(token)
        if (norm.isEmpty()) return true
        if (norm in lockedPlainKeys || norm in DISPLAY_QUALITY_TAGS) return true
        return "artist:" in norm || norm == "artist_collaboration" || norm.startsWith("by ")
    }

    private fun normalizeForDisplayStrip(token: String): String =
        token.trim('(', ')', '[', ']', '{', '}', ' ')
            .replace(Regex("""\s*:\s*"""), ":")
            .replace(Regex("""\s+"""), " ")
            .lowercase()
}
