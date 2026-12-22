package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.media.RecipeGenerationParameters
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.isNovelAiDialectModel

/**
 * On-demand high-fidelity prompt and sampling refinement used by manual Selection Direct and
 * deliberate redraws, keeping background auto-illustration fast by default.
 */
internal object HighFidelityPromptSupport {
    const val CONTEXT_WINDOW_CHARS = 1_200
    const val CONTEXT_MAX_PARAGRAPHS = 8
    private const val STEP_BOOST = 4
    private const val PAID_MAX_BOOSTED_STEPS = 36

    fun buildGuidance(useTags: Boolean): String = if (useTags) {
        "高还原精画模式：逐项对齐原文中的动作先后、人物相对空间站位、服装材质与配饰细节、视线方向、微表情与环境光影层次；" +
            "选用贴合剧情张力的电影感机位与景别，避免无依据的正面站桩。"
    } else {
        "高还原精画模式：请用细腻连贯的视觉语言完整还原原文的动作细节、人物空间关系、衣饰与道具纹理、微表情、视线交互与层次光影；" +
            "使用具有叙事张力的镜头角度与景深，避免静态正面站姿。"
    }

    /**
     * Moderately boosts sampling steps within provider safety limits for a single high-fidelity
     * request without mutating the user's saved global scheme settings.
     */
    fun enhanceGenerationParameters(
        base: RecipeGenerationParameters?,
        settings: ImageApiSettings
    ): RecipeGenerationParameters? {
        val sampling = settings.provider in setOf(ImageApiProvider.NOVELAI, ImageApiProvider.SD_WEBUI) ||
            isNovelAiDialectModel(settings.model)
        if (!sampling) return base
        val cap = if (settings.usesSafeSizeLock()) {
            ImageApiSettingsStore.FREE_TIER_MAX_STEPS
        } else {
            PAID_MAX_BOOSTED_STEPS
        }
        val currentSteps = (base?.steps ?: settings.effectiveSteps()).coerceAtLeast(1)
        val boostedSteps = (currentSteps + STEP_BOOST).coerceAtMost(maxOf(currentSteps, cap))
        return RecipeGenerationParameters(
            steps = boostedSteps,
            sampler = base?.sampler ?: settings.sampler.trim().ifBlank { "k_euler_ancestral" },
            scale = (base?.scale ?: settings.scale).coerceIn(0f, 10f),
            aspectRatio = base?.aspectRatio ?: settings.aspectRatio.takeIf(String::isNotBlank),
            resolution = base?.resolution ?: settings.resolution.takeIf(String::isNotBlank)
        )
    }
}
