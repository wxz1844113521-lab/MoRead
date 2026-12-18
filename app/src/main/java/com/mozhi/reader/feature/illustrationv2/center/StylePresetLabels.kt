package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.StylePresetStore
import com.mozhi.reader.core.illustration.vision.normalizeStylePixelSize

@Composable
internal fun stylePresetName(preset: StylePreset): String {
    val res = builtInStyleNameRes(preset.id) ?: return preset.name
    val defaultName = builtInStyleDefaultName(preset.id) ?: return preset.name
    return if (preset.name == defaultName) stringResource(res) else preset.name
}

internal fun builtInStyleNameRes(id: String): Int? = when (id) {
    "builtin-ink-xianxia" -> R.string.style_preset_builtin_ink_xianxia_name
    "builtin-anime-impasto" -> R.string.style_preset_builtin_anime_impasto_name
    "builtin-cinematic-realism" -> R.string.style_preset_builtin_cinematic_realism_name
    "builtin-cyber-neon" -> R.string.style_preset_builtin_cyber_neon_name
    else -> null
}

/** Default (stored Chinese) name for a seeded template; renamed presets keep showing the user's name. */
internal fun builtInStyleDefaultName(id: String): String? =
    StylePresetStore.BUILT_IN_PRESETS.firstOrNull { it.id == id }?.name

/** Formats a normalized pixel size for display: 832x1216 -> 832×1216. */
internal fun stylePixelSizeDisplay(size: String?): String? =
    normalizeStylePixelSize(size)?.replace('x', '×')

/** Compact model label used in preset summaries, e.g. NAI 4.5 / NAI 5. */
internal fun shortStyleModelName(model: String?): String? {
    val raw = model?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val lower = raw.lowercase()
    return when {
        lower.contains("nai-diffusion-5") -> "NAI 5"
        lower.contains("nai-diffusion-4-5") || lower.contains("nai-diffusion-4.5") -> "NAI 4.5"
        lower.contains("nai-diffusion-4") -> "NAI 4"
        lower.contains("nai-diffusion-3") -> "NAI 3"
        else -> raw
    }
}

/** Formats a CFG / scale value without redundant trailing zeros (5.5 -> "5.5", 5.0 -> "5"). */
internal fun formatStyleScale(value: Float): String =
    if (value.isFinite() && value == value.toInt().toFloat()) value.toInt().toString()
    else value.toString()