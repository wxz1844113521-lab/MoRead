package com.mozhi.reader.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.vision.InlineArtTweakKind
import com.mozhi.reader.core.illustration.vision.InlineArtTweakPreset
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.feature.illustrationv2.center.stylePresetName
import com.mozhi.reader.feature.illustrationv2.center.stylePresetPromptPreview

private val lightFallbackSwatches = listOf(Color(0xFF5D768C), Color(0xFF6A7D5C), Color(0xFFA66B76), Color(0xFF9C7A4C), Color(0xFF7B678E), Color(0xFF4F7D7A))
private val darkFallbackSwatches = listOf(Color(0xFF8AA8C4), Color(0xFF9AB289), Color(0xFFD295A1), Color(0xFFCFA874), Color(0xFFB09AC7), Color(0xFF7EB4B0))

internal fun styleSwatchColor(presetId: String, isDark: Boolean): Color = when (presetId) {
    "builtin-ink-xianxia" -> if (isDark) Color(0xFF7BB0A6) else Color(0xFF4D7970)
    "builtin-anime-impasto" -> if (isDark) Color(0xFFE09180) else Color(0xFFC26C5B)
    "builtin-cinematic-realism" -> if (isDark) Color(0xFFD2A46C) else Color(0xFF9A703E)
    "builtin-cyber-neon" -> if (isDark) Color(0xFFA296DE) else Color(0xFF6B5FA8)
    else -> (if (isDark) darkFallbackSwatches else lightFallbackSwatches)
        .let { pool -> pool[Math.floorMod(presetId.hashCode(), pool.size)] }
}

@Composable
internal fun StylePresetPickerRow(
    preset: StylePreset,
    active: Boolean,
    palette: ReaderPalette,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val swatch = styleSwatchColor(preset.id, palette.isDark)
    val preview = stylePresetPromptPreview(preset)
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        color = if (active) palette.accentContainer.copy(alpha = if (palette.isDark) 0.45f else 0.55f)
        else palette.onBackground.copy(alpha = if (palette.isDark) 0.055f else 0.035f),
        border = BorderStroke(if (active) 1.dp else 0.5.dp, if (active) palette.accent.copy(alpha = 0.55f) else palette.glassBorder),
        modifier = Modifier.fillMaxWidth().testTag("reader-style-preset-${preset.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(Modifier.width(3.5.dp).height(32.dp).clip(RoundedCornerShape(999.dp)).background(swatch))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stylePresetName(preset),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (active) {
                        Surface(shape = RoundedCornerShape(999.dp), color = palette.accent.copy(alpha = if (palette.isDark) 0.22f else 0.14f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)) {
                                Icon(Icons.Outlined.CheckCircle, null, tint = palette.accent, modifier = Modifier.size(11.dp))
                                Text(stringResource(R.string.v139_quick_style_current), style = MaterialTheme.typography.labelSmall, color = palette.accent, maxLines = 1)
                            }
                        }
                    }
                }
                if (preview.isNotBlank()) {
                    Text(preview, style = MaterialTheme.typography.bodySmall, color = palette.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Icon(Icons.Outlined.ChevronRight, null, tint = if (active) palette.accent else palette.muted, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun TweakCustomTagChip(
    preset: InlineArtTweakPreset,
    palette: ReaderPalette,
    enabled: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = palette.accentContainer.copy(alpha = if (palette.isDark) 0.48f else 0.62f),
        border = BorderStroke(0.75.dp, palette.accent.copy(alpha = 0.34f))
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.clickable(enabled = enabled, onClick = onSelect)
                    .padding(start = 11.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
                    .testTag("tweak-custom-tag-${preset.id}")
            ) { Text(preset.name, style = MaterialTheme.typography.labelMedium, color = palette.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Box(
                Modifier.clickable(enabled = enabled, onClick = onDelete)
                    .padding(start = 2.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)
                    .testTag("tweak-preset-delete-${preset.id}")
            ) { Icon(Icons.Outlined.Close, stringResource(R.string.v139_quick_tweak_delete_custom_cd, preset.name), tint = palette.muted, modifier = Modifier.size(14.dp)) }
        }
    }
}

@Composable
internal fun TweakInlineAddForm(
    kind: InlineArtTweakKind,
    name: String,
    description: String,
    palette: ReaderPalette,
    enabled: Boolean,
    onNameChange: (String) -> Unit,
    onDescriptionChange: (String) -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit
) {
    val fieldColors = quickPickerTextFieldColors(palette)
    val isComp = kind == InlineArtTweakKind.COMPOSITION
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.onBackground.copy(alpha = if (palette.isDark) 0.06f else 0.035f),
        border = BorderStroke(0.75.dp, palette.accent.copy(alpha = 0.32f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = name, onValueChange = onNameChange, enabled = enabled, singleLine = true,
                label = { Text(stringResource(R.string.v139_quick_tweak_custom_name_label)) },
                placeholder = { Text(stringResource(if (isComp) R.string.v139_quick_tweak_custom_name_hint_comp else R.string.v139_quick_tweak_custom_name_hint_expr), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                shape = RoundedCornerShape(12.dp), colors = fieldColors, textStyle = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth().testTag("tweak-custom-name-input")
            )
            OutlinedTextField(
                value = description, onValueChange = onDescriptionChange, enabled = enabled, singleLine = true,
                label = { Text(stringResource(R.string.v139_quick_tweak_custom_desc_label)) },
                placeholder = { Text(stringResource(if (isComp) R.string.v139_quick_tweak_custom_desc_hint_comp else R.string.v139_quick_tweak_custom_desc_hint_expr), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                shape = RoundedCornerShape(12.dp), colors = fieldColors, textStyle = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth().testTag("tweak-custom-desc-input")
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onCancel, enabled = enabled, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                    Text(stringResource(R.string.v139_quick_tweak_custom_cancel), color = palette.muted)
                }
                Button(
                    onClick = onSave, enabled = enabled && name.trim().isNotEmpty(), shape = RoundedCornerShape(999.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent, contentColor = palette.onAccent,
                        disabledContainerColor = palette.onBackground.copy(alpha = 0.12f), disabledContentColor = palette.muted
                    ),
                    modifier = Modifier.testTag("tweak-custom-save-btn")
                ) {
                    Text(stringResource(R.string.v139_quick_tweak_custom_save), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
internal fun quickPickerTextFieldColors(palette: ReaderPalette) = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = palette.onBackground.copy(alpha = if (palette.isDark) 0.05f else 0.03f),
    unfocusedContainerColor = palette.onBackground.copy(alpha = if (palette.isDark) 0.05f else 0.03f),
    focusedBorderColor = palette.accent.copy(alpha = 0.58f), unfocusedBorderColor = palette.glassBorder,
    focusedTextColor = palette.onBackground, unfocusedTextColor = palette.onBackground,
    focusedLabelColor = palette.accent, unfocusedLabelColor = palette.muted,
    focusedPlaceholderColor = palette.muted, unfocusedPlaceholderColor = palette.muted, cursorColor = palette.accent
)
