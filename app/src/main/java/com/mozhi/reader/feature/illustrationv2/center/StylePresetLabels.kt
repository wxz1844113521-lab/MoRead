package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.vision.StylePreset

@Composable
internal fun stylePresetName(preset: StylePreset): String =
    builtInStyleNameRes(preset.id)?.let { stringResource(it) } ?: preset.name

internal fun builtInStyleNameRes(id: String): Int? = when (id) {
    "builtin-ink-xianxia" -> R.string.style_preset_builtin_ink_xianxia_name
    "builtin-anime-impasto" -> R.string.style_preset_builtin_anime_impasto_name
    "builtin-cinematic-realism" -> R.string.style_preset_builtin_cinematic_realism_name
    "builtin-cyber-neon" -> R.string.style_preset_builtin_cyber_neon_name
    else -> null
}