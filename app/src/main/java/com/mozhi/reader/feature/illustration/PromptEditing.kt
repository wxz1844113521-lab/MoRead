package com.mozhi.reader.feature.illustration

import com.mozhi.reader.ai.media.ImageRecipe

/**
 * 场景微调只补充当前画面事实，画风、人物外观和参考图仍由配方组装。
 * 最终接管则把用户文本作为完整正向请求，不能再由自动拼装悄悄覆盖。
 */
enum class PromptEditMode {
    SCENE,
    EXACT
}

internal fun ImageRecipe.applyPromptEditing(
    mode: PromptEditMode,
    sceneDirection: String,
    prompt: String,
    negative: String
): ImageRecipe {
    val cleanNegative = negative.trim()
    val withNegative = if (cleanNegative.isBlank()) this else copy(style = style.copy(negative = cleanNegative))
    return when (mode) {
        PromptEditMode.SCENE -> withNegative.copy(
            shot = withNegative.shot.copy(userDirection = sceneDirection.trim()),
            promptOverride = "",
            exactRequest = false
        )
        PromptEditMode.EXACT -> withNegative.copy(
            promptOverride = prompt.trim(),
            exactRequest = true
        )
    }
}
