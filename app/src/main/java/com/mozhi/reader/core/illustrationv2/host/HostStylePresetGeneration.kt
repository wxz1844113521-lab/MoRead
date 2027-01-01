package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.media.RecipeGenerationParameters
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.effectivePixelSize
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.isNovelAiDialectModel
import com.mozhi.reader.core.media.sizeOptions
import kotlin.math.abs

/**
 * Returns the pixel size a style preset contributes to a pixel-size provider (NovelAI, SD-WebUI,
 * ComfyUI, OpenAI, ...), passed through the settings guard rails (free-tier clamp included).
 * Aspect-ratio providers such as Gemini / Grok receive [stylePresetAspectRatio] instead.
 */
internal fun stylePresetTargetSize(
    preset: StylePreset?,
    settings: ImageApiSettings
): String? {
    if (preset == null) return null
    val pixelSize = preset.effectivePixelSize() ?: return null
    if (settings.sizeOptions().isEmpty()) return null
    return settings.effectiveSizeFor(pixelSize).trim().takeIf { it.isNotEmpty() }
}

/** Maps a preset's pixel size to the aspect-ratio vocabulary used by Gemini / Grok providers. */
internal fun stylePresetAspectRatio(preset: StylePreset?): String? {
    val size = preset?.effectivePixelSize() ?: return null
    val parts = size.split('x')
    val width = parts.getOrNull(0)?.toIntOrNull() ?: return null
    val height = parts.getOrNull(1)?.toIntOrNull() ?: return null
    return when (size) {
        "832x1216", "1024x1536" -> "2:3"
        "1216x832", "1536x1024" -> "3:2"
        "1024x1024" -> "1:1"
        else -> aspectRatioForPixels(width, height)
    }
}

private val KNOWN_ASPECT_RATIOS = listOf(
    "1:1" to 1.0,
    "2:3" to 2.0 / 3.0,
    "3:2" to 3.0 / 2.0,
    "3:4" to 3.0 / 4.0,
    "4:3" to 4.0 / 3.0,
    "4:5" to 4.0 / 5.0,
    "5:4" to 5.0 / 4.0,
    "9:16" to 9.0 / 16.0,
    "16:9" to 16.0 / 9.0,
    "21:9" to 21.0 / 9.0
)

private fun aspectRatioForPixels(width: Int, height: Int): String {
    if (width == height) return "1:1"
    val ratio = width.toDouble() / height.toDouble()
    val exact = KNOWN_ASPECT_RATIOS.firstOrNull { (_, value) -> abs(value - ratio) < 0.01 }?.first
    if (exact != null) return exact
    return if (ratio < 1.0) "2:3" else "3:2"
}

/**
 * Derives this-session generation defaults from a bound active style preset without mutating the
 * user's global scheme settings. Returns null when the preset contributes neither bound sampling
 * parameters nor an aspect ratio for an aspect-ratio provider.
 */
internal fun stylePresetGenerationParameters(
    preset: StylePreset?,
    settings: ImageApiSettings
): RecipeGenerationParameters? {
    if (preset == null) return null
    val hasBound = preset.boundSteps != null || preset.boundScale != null ||
        preset.boundSampler?.isNotBlank() == true
    val sampling = settings.provider in setOf(ImageApiProvider.NOVELAI, ImageApiProvider.SD_WEBUI) ||
        isNovelAiDialectModel(settings.model)
    val presetAspect = stylePresetAspectRatio(preset)
    val aspectProvider = settings.sizeOptions().isEmpty()
    val wantsAspect = aspectProvider && presetAspect != null
    val includeSampling = sampling && hasBound
    if (!includeSampling && !wantsAspect) return null
    val maxSteps = if (settings.usesSafeSizeLock()) ImageApiSettingsStore.FREE_TIER_MAX_STEPS else 50
    val aspectRatio = if (wantsAspect) {
        presetAspect ?: settings.aspectRatio.takeIf(String::isNotBlank)
    } else {
        settings.aspectRatio.takeIf(String::isNotBlank)
    }
    return RecipeGenerationParameters(
        steps = if (includeSampling) (preset.boundSteps ?: settings.effectiveSteps()).coerceIn(1, maxSteps) else null,
        sampler = if (includeSampling) {
            preset.boundSampler?.trim()?.takeIf { it.isNotEmpty() }
                ?: settings.sampler.trim().ifBlank { "k_euler_ancestral" }
        } else null,
        scale = if (includeSampling) (preset.boundScale ?: settings.scale).coerceIn(0f, 10f) else null,
        aspectRatio = aspectRatio,
        resolution = settings.resolution.takeIf(String::isNotBlank)
    )
}

/** Returns a user-readable hint when the active style preset specifies a different bound model. */
internal fun stylePresetModelMismatchWarning(style: StylePreset?, activeModel: String): String? {
    val bound = style?.boundModel?.trim()?.takeIf(String::isNotEmpty) ?: return null
    val active = activeModel.trim().takeIf(String::isNotEmpty) ?: return null
    if (active.contains(bound, ignoreCase = true) || bound.contains(active, ignoreCase = true)) return null
    return "画风预设「${style.name}」建议模型 $bound，当前方案为 $active"
}