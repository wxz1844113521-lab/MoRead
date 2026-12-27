package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.illustration.vision.InlineArtTweakKind
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.composeStyleNegative
import com.mozhi.reader.core.illustration.vision.composeStylePrompt
import com.mozhi.reader.core.illustrationv2.host.stylePresetGenerationParameters
import com.mozhi.reader.core.illustrationv2.host.stylePresetTargetSize
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImagePurpose

/**
 * 正文插图「原地微操」的提示词纯规则：全角括号备注剥离、中文直发判定与原地重画配方重建。
 * 放在 ai 层不包含任何可见文案，便于单元测试直接覆盖。
 */
object ReaderInlineArtPrompts {
    private val FULL_WIDTH_NOTE = Regex("（[^（）]*）")
    private val SPACES = Regex("[ \\t]+")
    private val WEIGHT_WRAPPER_REGEX = Regex("""^\s*(?:\d+(?:\.\d+)?\s*::\s*)?(.*?)(?:\s*::)?\s*$""")
    private val NO_HUMANS_TAG_REGEX = Regex("""^no\s+humans?$""", RegexOption.IGNORE_CASE)
    private val SOLO_TAG_REGEX = Regex("""^solo(?:[ _]focus)?$""", RegexOption.IGNORE_CASE)
    private val NATURAL_COUNT_TOKEN_REGEX = Regex("""\b(\d+)\s*(?:girls?|boys?)\b""", RegexOption.IGNORE_CASE)

    /**
     * Keeps [base]'s frozen character slots for same-scene tweaks, wardrobe swaps, and style swaps,
     * while clearing stale slots when [newPositive] explicitly declares a conflicting headcount
     * (e.g. `no humans`, `solo` with 2+ slots, or explicit count != `frozenCharacterPrompts.size`).
     */
    fun shouldKeepFrozenCharacterSlots(
        base: ImageRecipe,
        newPositive: String,
        preserveStyleAndRefs: Boolean
    ): Boolean {
        val frozen = base.frozenCharacterPrompts.orEmpty()
        if (!preserveStyleAndRefs || frozen.isEmpty()) return false
        val slotCount = frozen.size
        val positive = newPositive.trim()
        if (positive.isEmpty()) return true
        val tokens = splitTopLevelPromptTokens(positive)
            .map { WEIGHT_WRAPPER_REGEX.matchEntire(it.trim())?.groupValues?.get(1)?.trim() ?: it.trim() }
            .flatMap { it.split(',', '，', '\n') }
            .map { it.trim('(', ')', '[', ']', '{', '}', ' ').lowercase() }
            .filter(String::isNotEmpty)
        if (tokens.any { NO_HUMANS_TAG_REGEX.matches(it) }) return false
        if (slotCount > 1 && tokens.any { SOLO_TAG_REGEX.matches(it) }) return false
        val declaredCount = tokens.sumOf { token ->
            NATURAL_COUNT_TOKEN_REGEX.findAll(token).sumOf { match -> match.groupValues[1].toIntOrNull() ?: 0 }
        }
        return declaredCount == 0 || declaredCount == slotCount
    }

    /** 剥离全角括号（…）备注（支持嵌套），保留换行并把每行空白与首尾残留逗号收紧。 */
    fun stripFullWidthNotes(text: String): String {
        var current = text
        while (true) {
            val next = FULL_WIDTH_NOTE.replace(current, " ")
            if (next == current) break
            current = next
        }
        return current.split('\n').joinToString("\n") { line ->
            line.replace(SPACES, " ").trim().trim(',').trim()
        }.trim()
    }

    /** 仅 NovelAI V5 系列模型支持中文直发；其余模型需要先翻译为英文标签。 */
    fun supportsDirectChinese(settings: ImageApiSettings): Boolean =
        settings.provider == ImageApiProvider.NOVELAI &&
            settings.model.trim().startsWith("nai-diffusion-5", ignoreCase = true)

    fun requiresTranslation(settings: ImageApiSettings, prompt: String): Boolean =
        settings.provider != ImageApiProvider.PIXIV && prompt.containsHan() && !supportsDirectChinese(settings)

    fun translationAdvice(negative: Boolean): String = if (negative) {
        "Translate any Chinese into concise English negative tags; keep the original meaning and output tags only."
    } else {
        "Translate any Chinese into concise English image tags; keep every visual detail and output tags only."
    }

    /** True only when the user explicitly requests changing the art style / preset. */
    fun isStyleChangeInstruction(instruction: String): Boolean {
        val text = instruction.trim().lowercase()
        if (text.isEmpty()) return false
        return listOf("换画风", "切换画风", "改画风", "更换画风", "换风格", "change style", "change art style", "swap style")
            .any(text::contains)
    }

    /** True when a persisted Chinese summary is missing, non-Chinese, or too short (e.g. a 4-char title). */
    fun isChineseSummaryTooShort(summary: String, rawEnglishPrompt: String): Boolean =
        ReaderInlineArtDisplaySupport.isChineseSummaryTooShort(summary, rawEnglishPrompt)

    /** Strips locked style prefixes, artist tags, and pure quality tags before Chinese display translation. */
    fun stripLockedStylePrefixForDisplay(
        positive: String,
        art: IllustrationEntity,
        activeBookStyle: StylePreset? = null
    ): String = ReaderInlineArtDisplaySupport.stripLockedStylePrefixForDisplay(
        positive, art, activeBookStyle, ::splitTopLevelPromptTokens
    )

    /** Builds incremental Chinese-to-English delta-sync advice preserving all unchanged tags verbatim. */
    fun buildChineseDeltaSyncAdvice(originalChinese: String, editedChinese: String): String =
        ReaderInlineArtDisplaySupport.buildChineseDeltaSyncAdvice(originalChinese, editedChinese)

    /** Stable cache key for memoizing auto-translated Chinese descriptions of old English-only images. */
    fun chineseDraftCacheKey(art: com.mozhi.reader.core.database.entity.IllustrationEntity): String =
        "${art.id}:${art.prompt.trim().hashCode()}"

    fun tweakAdvice(
        userInstruction: String,
        sourceText: String,
        includeSourceText: Boolean = false
    ): String {
        val rawInstruction = userInstruction.trim()
        val instruction = rawInstruction.ifBlank {
            "在保持人物容貌与画风完全一致的前提下，微调构图视角或细节光影，提升完成度。"
        }
        val styleRule = if (isStyleChangeInstruction(instruction)) {
            "仅按要求调整画风表达，保留人物身份与核心剧情。"
        } else {
            "重要：仅针对指定局部做精准轻量修改，严禁改写或丢弃原有画风基调、画风前缀、角色恒定容貌与质量标签；输出尽量精简。"
        }
        val context = if (includeSourceText || rawInstruction.isBlank()) sourceText.trim().take(280) else ""
        return if (context.isBlank()) {
            "$styleRule\n修改指令：$instruction"
        } else {
            "$styleRule\n原文：$context\n修改指令：$instruction"
        }
    }

    /**
     * Deterministically re-anchors locked style/artist tags onto [positive] whenever [preserveStyleAndRefs]
     * is true so LLM prompt rewrites or Chinese-to-English round-trips never drop the original art style.
     */
    fun enforceLockedStylePrompt(
        positive: String,
        art: IllustrationEntity,
        activeBookStyle: StylePreset? = null,
        preserveStyleAndRefs: Boolean = true,
        useTags: Boolean = true
    ): String {
        val clean = positive.trim()
        if (!preserveStyleAndRefs || clean.isEmpty()) return clean
        val decoded = ImageRecipeCodec.decode(art.recipeJson)
        val defaultStyle = StyleSpec()
        val hasExplicitRecipeStyle = decoded != null && (
            decoded.style.presetId != defaultStyle.presetId ||
                decoded.style.tags != defaultStyle.tags ||
                decoded.style.fixedPositive.isNotBlank() ||
                decoded.lockedStylePositive.isNotBlank()
            )
        val styleChunks = buildList {
            decoded?.lockedStylePositive?.trim()?.takeIf(String::isNotBlank)?.let(::add)
            decoded?.style?.fixedPositive?.trim()?.takeIf(String::isNotBlank)?.let(::add)
            if (hasExplicitRecipeStyle) {
                decoded?.style?.tags?.trim()?.takeIf(String::isNotBlank)?.let(::add)
            }
            if (isEmpty()) {
                activeBookStyle?.let(::composeStylePrompt)?.trim()?.takeIf(String::isNotBlank)?.let(::add)
            }
            extractArtistStylePrefix(art.prompt).takeIf(String::isNotBlank)?.let(::add)
        }
        if (styleChunks.isEmpty()) return clean
        val lockedPrefix = if (useTags) {
            ImagePromptQuality.mergeUniqueTags(*styleChunks.toTypedArray())
        } else {
            styleChunks.distinct().joinToString(", ")
        }
        if (lockedPrefix.isBlank()) return clean
        return if (useTags) {
            ImagePromptQuality.mergeUniqueTags(lockedPrefix, clean)
        } else if (clean.contains(lockedPrefix, ignoreCase = true)) {
            clean
        } else {
            "$lockedPrefix, $clean"
        }
    }

    /** Extracts explicit `artist:...` / weighted artist tags from a historical prompt as a style safeguard. */
    internal fun extractArtistStylePrefix(prompt: String): String {
        if (prompt.isBlank()) return ""
        return splitTopLevelPromptTokens(prompt)
            .map(String::trim)
            .filter { token ->
                val lower = token.lowercase()
                "artist:" in lower || lower.startsWith("by ") ||
                    (lower.contains("::") && ("artist" in lower || "style" in lower))
            }
            .distinct()
            .joinToString(", ")
    }

    /** Splits prompt tokens by commas/newlines without slicing inside `::...::` weight blocks. */
    private fun splitTopLevelPromptTokens(prompt: String): List<String> {
        val tokens = mutableListOf<String>()
        val current = StringBuilder()
        var inWeightBlock = false
        var i = 0
        while (i < prompt.length) {
            if (prompt.startsWith("::", i)) {
                inWeightBlock = !inWeightBlock
                current.append("::")
                i += 2
                continue
            }
            val ch = prompt[i]
            if (!inWeightBlock && (ch == ',' || ch == '，' || ch == '\n')) {
                tokens += current.toString()
                current.clear()
            } else {
                current.append(ch)
            }
            i++
        }
        if (current.isNotEmpty()) tokens += current.toString()
        return tokens
    }

    /**
     * 基于原图配方重建一份「原地重画」配方：
     * - [preserveStyleAndRefs] = true（默认，除「换画风」外全部快捷与手动微调）：
     *   严格保留原图画风预设、固定画风前缀、画风参数、角色恒定容貌与主参考图以及画风渠道绑定！
     * - [preserveStyleAndRefs] = false（仅「换画风」时使用）：
     *   清空旧画风参考图、旧固定前缀与渠道绑定，让当前激活画风重新演绎。
     */
    fun inlineRecipeFor(
        art: com.mozhi.reader.core.database.entity.IllustrationEntity,
        positive: String,
        negativeOverride: String? = null,
        panelMode: ComicPanelMode = ComicPanelMode.SINGLE,
        preserveStyleAndRefs: Boolean = true,
        chineseSummaryOverride: String? = null,
        lockedStylePositiveOverride: String? = null
    ): ImageRecipe {
        val decoded = ImageRecipeCodec.decode(art.recipeJson)
        val base = decoded ?: ImageRecipe(
            style = StyleSpec(presetId = "", natural = "", tags = "", negative = "", fixedPositive = ""),
            purpose = ImagePurpose.INLINE
        )
        val effectivePanelCount = if (panelMode.isMultiPanel) panelMode.panelCount else decoded?.comicPanelCount ?: 1
        val effectiveSize = if (panelMode.isMultiPanel) {
            ComicPanelPromptSupport.preferredCanvasSize(panelMode, base.size)
        } else base.size
        val keepFrozenSlots = shouldKeepFrozenCharacterSlots(base, positive, preserveStyleAndRefs)
        return base.copy(
            style = if (preserveStyleAndRefs) {
                base.style.copy(negative = negativeOverride ?: base.style.negative)
            } else {
                base.style.copy(
                    referenceIds = emptyList(),
                    fixedPositive = "",
                    generation = null,
                    negative = negativeOverride ?: base.style.negative
                )
            },
            cast = if (preserveStyleAndRefs) base.cast else emptyList(),
            shot = if (preserveStyleAndRefs) base.shot else ShotSpec(),
            references = if (preserveStyleAndRefs) base.references else emptyList(),
            seed = null,
            seedIsAutomatic = false,
            size = effectiveSize,
            backend = if (preserveStyleAndRefs) base.backend else "",
            promptOverride = positive,
            generationChannelPresetId = if (preserveStyleAndRefs) base.generationChannelPresetId else null,
            exactRequest = true,
            generation = if (preserveStyleAndRefs) base.generation else null,
            referenceVersions = if (preserveStyleAndRefs) base.referenceVersions else emptyMap(),
            automaticRouting = false,
            promptDialectTags = if (preserveStyleAndRefs) base.promptDialectTags else null,
            generationChannelBound = if (preserveStyleAndRefs) base.generationChannelBound else false,
            generationChannelConfigHash = if (preserveStyleAndRefs) base.generationChannelConfigHash else "",
            evidence = if (preserveStyleAndRefs) base.evidence else emptyList(),
            editStrength = null,
            taskInstruction = "",
            useAdvancedRules = false,
            frozenCharacterPrompts = if (keepFrozenSlots) base.frozenCharacterPrompts else emptyList(),
            characterCenters = if (keepFrozenSlots) base.characterCenters else emptyList(),
            characterNegativePrompts = if (keepFrozenSlots) base.characterNegativePrompts else emptyList(),
            savedAudit = null,
            editSourceVersion = null,
            planStatus = ImagePlanStatus.READY,
            planFailureReason = "",
            comicPanelCount = effectivePanelCount,
            lockedStylePositive = if (preserveStyleAndRefs) {
                lockedStylePositiveOverride?.trim()?.takeIf(String::isNotBlank) ?: base.lockedStylePositive
            } else {
                ""
            },
            chinesePromptSummary = chineseSummaryOverride?.trim()?.takeIf(String::isNotBlank)
                ?: base.chinesePromptSummary
        )
    }

    /**
     * Builds a locked partial-tweak instruction for composition or facial expression adjustments.
     * Deliberately avoids style-swap trigger phrases so [isStyleChangeInstruction] remains false.
     */
    fun buildLockedPartialTweakInstruction(
        kind: InlineArtTweakKind,
        label: String,
        instruction: String
    ): String {
        val cleanLabel = label.trim()
        val cleanInstruction = instruction.trim().ifBlank { cleanLabel }
        val target = when {
            cleanInstruction.isBlank() && kind == InlineArtTweakKind.COMPOSITION -> "优化当前镜头机位与构图层次"
            cleanInstruction.isBlank() -> "自然调整人物面部情绪与神态"
            cleanLabel.isNotBlank() && !cleanInstruction.equals(cleanLabel, ignoreCase = true) ->
                "「$cleanLabel」：$cleanInstruction"
            else -> cleanInstruction
        }
        return when (kind) {
            InlineArtTweakKind.COMPOSITION ->
                "仅局部调整镜头构图与机位视角，目标：$target。" +
                    "严格保持原有画风、画师词、笔触光影基调、角色恒定容貌（发型、发色、瞳色、五官体型）、" +
                    "服装穿搭、人物神态、剧情动作与参考图一致性完全不变。"
            InlineArtTweakKind.EXPRESSION ->
                "仅局部调整人物面部表情与神态细节，目标：$target。" +
                    "严格保持原有画风、画师词、笔触光影基调、镜头构图、动作姿态、角色恒定容貌（发型、发色、瞳色、五官体型）、" +
                    "服装穿搭、场景背景与参考图一致性完全不变。"
        }
    }

    /**
     * Builds a prompt-revision instruction to switch an illustration's visual style to [preset]
     * while preserving character identity, permanent appearance, core composition, and story action.
     */
    fun buildStylePresetSwapInstruction(preset: StylePreset): String {
        val styleName = preset.name.trim().ifBlank { preset.id }
        val stylePrompt = composeStylePrompt(preset)
        return buildString {
            append("切换画风为「").append(styleName).append("」。")
            if (stylePrompt.isNotBlank()) {
                append("目标画风与画师词：").append(stylePrompt).append("。")
            }
            append("请彻底移除原提示词中的旧画风词、旧画师标签与冲突渲染媒介词，并自然融入上述目标画风词。")
            append("严格保留人物身份、角色恒定容貌（发型、发色、瞳色、五官体型）、核心构图、服装与剧情动作不变。")
        }
    }

    /**
     * Rebuilds an in-place redraw recipe for switching to [preset]:
     * - Replaces style spec, generation params, and target canvas size from [preset];
     * - Clears old style references (`ReferenceKind.STYLE`) and old channel bindings;
     * - Strictly preserves character cast, character references (`ReferenceKind.CHARACTER`),
     *   their reference versions, frozen character prompts, centers, and negative prompts.
     */
    fun buildStylePresetSwapRecipe(
        art: IllustrationEntity,
        preset: StylePreset,
        positive: String,
        negativeOverride: String?,
        settings: ImageApiSettings,
        panelMode: ComicPanelMode = ComicPanelMode.SINGLE
    ): ImageRecipe {
        val decoded = ImageRecipeCodec.decode(art.recipeJson)
        val base = decoded ?: ImageRecipe(
            style = StyleSpec(presetId = "", natural = "", tags = "", negative = "", fixedPositive = ""),
            purpose = ImagePurpose.INLINE
        )
        val stylePrompt = composeStylePrompt(preset)
        val styleGen = stylePresetGenerationParameters(preset, settings)
        val styleSize = stylePresetTargetSize(preset, settings)
        val baseSize = styleSize ?: base.size
        val effectiveSize = if (panelMode.isMultiPanel) {
            ComicPanelPromptSupport.preferredCanvasSize(panelMode, baseSize)
        } else baseSize
        val effectivePanelCount = if (panelMode.isMultiPanel) panelMode.panelCount else decoded?.comicPanelCount ?: 1
        val rawMergedNegative = ImagePromptQuality.mergeUniqueTags(
            composeStyleNegative(preset),
            negativeOverride ?: base.style.negative
        )
        val isNsfw = WardrobeInlineArtBridge.isIntimateOrNsfw(
            explicitNsfw = decoded?.nsfw == true,
            sourceText = art.sourceText,
            prompt = positive.ifBlank { art.prompt }
        )
        val mergedNegative = if (isNsfw) NsfwPromptSanitizer.sanitizeNegativePrompt(rawMergedNegative) else rawMergedNegative
        val keptRefs = base.references.filter { it.kind == ReferenceKind.CHARACTER }
        val keptRefVersions = base.referenceVersions.filterKeys { key -> keptRefs.any { it.assetId == key } }
        return base.copy(
            style = base.style.copy(
                presetId = preset.id, natural = stylePrompt, tags = stylePrompt, negative = mergedNegative,
                seed = null, referenceIds = emptyList(), fixedPositive = "", generation = styleGen, size = styleSize
            ),
            cast = base.cast,
            shot = base.shot,
            references = keptRefs,
            referenceVersions = keptRefVersions,
            seed = null,
            seedIsAutomatic = false,
            size = effectiveSize,
            backend = "",
            promptOverride = positive,
            generationChannelPresetId = null,
            exactRequest = true,
            generation = styleGen,
            automaticRouting = false,
            promptDialectTags = null,
            generationChannelBound = false,
            generationChannelConfigHash = "",
            evidence = emptyList(),
            editStrength = null,
            taskInstruction = "",
            useAdvancedRules = false,
            frozenCharacterPrompts = base.frozenCharacterPrompts,
            characterCenters = base.characterCenters,
            characterNegativePrompts = base.characterNegativePrompts,
            savedAudit = null,
            editSourceVersion = null,
            planStatus = ImagePlanStatus.READY,
            planFailureReason = "",
            comicPanelCount = effectivePanelCount,
            lockedStylePositive = stylePrompt,
            chinesePromptSummary = base.chinesePromptSummary
        )
    }
}