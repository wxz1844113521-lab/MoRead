package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.media.RecipeGenerationParameters
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.isNovelAiDialectModel

/**
 * Derives this-session generation defaults from a bound active style preset without mutating the
 * user's global scheme settings. Returns null when the preset has no bound sampling parameters or
 * the active provider is not a sampling dialect.
 */
internal fun stylePresetGenerationParameters(
    preset: StylePreset?,
    settings: ImageApiSettings
): RecipeGenerationParameters? {
    if (preset == null) return null
    val hasBound = preset.boundSteps != null || preset.boundScale != null ||
        preset.boundSampler?.isNotBlank() == true
    if (!hasBound) return null
    val sampling = settings.provider in setOf(ImageApiProvider.NOVELAI, ImageApiProvider.SD_WEBUI) ||
        isNovelAiDialectModel(settings.model)
    if (!sampling) return null
    val maxSteps = if (settings.usesSafeSizeLock()) ImageApiSettingsStore.FREE_TIER_MAX_STEPS else 50
    return RecipeGenerationParameters(
        steps = (preset.boundSteps ?: settings.effectiveSteps()).coerceIn(1, maxSteps),
        sampler = preset.boundSampler?.trim()?.takeIf { it.isNotEmpty() }
            ?: settings.sampler.trim().ifBlank { "k_euler_ancestral" },
        scale = (preset.boundScale ?: settings.scale).coerceIn(0f, 10f),
        aspectRatio = settings.aspectRatio.takeIf(String::isNotBlank),
        resolution = settings.resolution.takeIf(String::isNotBlank)
    )
}