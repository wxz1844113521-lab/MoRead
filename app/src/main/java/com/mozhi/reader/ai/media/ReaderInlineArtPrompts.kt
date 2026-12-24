package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.containsHan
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
        prompt.containsHan() && !supportsDirectChinese(settings)

    fun translationAdvice(negative: Boolean): String = if (negative) {
        "Translate any Chinese into concise English negative tags; keep the original meaning and output tags only."
    } else {
        "Translate any Chinese into concise English image tags; keep every visual detail and output tags only."
    }

    fun tweakAdvice(userInstruction: String, sourceText: String): String {
        val instruction = userInstruction.trim().ifBlank {
            "在保持人物与场景一致的前提下，换一个视角、构图或瞬间，让画面更有新鲜感。"
        }
        val context = sourceText.trim().take(400)
        return if (context.isBlank()) {
            "根据指令微调当前画面提示词：$instruction"
        } else {
            "根据原文语境与指令微调当前画面提示词。原文：$context\n指令：$instruction"
        }
    }

    /**
     * 基于原图配方重建一份独立的「原地重画」配方：保留画风提示词与尺寸，清空旧渠道绑定、
     * 参考图、人物槽与审计信息，让当前激活生图方案按 [positive] 直接出图。
     */
    fun inlineRecipeFor(
        art: com.mozhi.reader.core.database.entity.IllustrationEntity,
        positive: String,
        negativeOverride: String? = null,
        panelMode: ComicPanelMode = ComicPanelMode.SINGLE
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
        return base.copy(
            style = base.style.copy(
                referenceIds = emptyList(),
                fixedPositive = "",
                generation = null,
                negative = negativeOverride ?: base.style.negative
            ),
            cast = emptyList(),
            shot = ShotSpec(),
            references = emptyList(),
            seed = null,
            seedIsAutomatic = false,
            size = effectiveSize,
            backend = "",
            promptOverride = positive,
            generationChannelPresetId = null,
            exactRequest = true,
            generation = null,
            referenceVersions = emptyMap(),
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
            comicPanelCount = effectivePanelCount
        )
    }
}