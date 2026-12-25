package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.composeStylePrompt
import com.mozhi.reader.core.illustration.vision.effectivePixelSize
import com.mozhi.reader.core.illustration.vision.inferStylePresetName
import com.mozhi.reader.core.illustration.vision.normalizeStylePixelSize
import com.mozhi.reader.feature.settings.StylePresetAuditBanner
import com.mozhi.reader.ui.components.MoReadBottomSheet

private const val STYLE_SIZE_FOLLOW = "follow"
private const val STYLE_SIZE_CUSTOM = "custom"
private val STANDARD_STYLE_SIZES = listOf("832x1216", "1216x832", "1024x1024")

private fun styleSizeChoice(size: String?): String {
    val normalized = normalizeStylePixelSize(size) ?: return STYLE_SIZE_FOLLOW
    return if (normalized in STANDARD_STYLE_SIZES) normalized else STYLE_SIZE_CUSTOM
}

/** Paper-ink bottom sheet for creating or editing a style preset (seeded templates included). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StylePresetEditorSheet(
    initial: StylePreset,
    isNew: Boolean,
    busy: Boolean,
    failed: Boolean,
    currentDefaults: StylePresetSchemeDefaults?,
    onDismiss: () -> Unit,
    onSave: (StylePreset) -> Unit,
    capabilities: ImageCapabilities? = null,
    hasStyleRefs: Boolean = false
) {
    MoReadBottomSheet(onDismissRequest = { if (!busy) onDismiss() }) {
        StylePresetEditorContent(
            initial = initial,
            isNew = isNew,
            busy = busy,
            failed = failed,
            currentDefaults = currentDefaults,
            onDismiss = onDismiss,
            onSave = onSave,
            capabilities = capabilities,
            hasStyleRefs = hasStyleRefs
        )
    }
}

@Composable
internal fun StylePresetEditorContent(
    initial: StylePreset,
    isNew: Boolean,
    busy: Boolean,
    failed: Boolean,
    currentDefaults: StylePresetSchemeDefaults?,
    onDismiss: () -> Unit,
    onSave: (StylePreset) -> Unit,
    modifier: Modifier = Modifier,
    capabilities: ImageCapabilities? = null,
    hasStyleRefs: Boolean = false
) {
    var artistText by remember(initial.id) { mutableStateOf(composeStylePrompt(initial)) }
    var name by remember(initial.id) { mutableStateOf(initial.name) }
    var note by remember(initial.id) { mutableStateOf(initial.note) }
    var negative by remember(initial.id) { mutableStateOf(initial.negativeTags) }
    val initialSize = remember(initial.id) { initial.effectivePixelSize() }
    var sizeChoice by remember(initial.id) { mutableStateOf(styleSizeChoice(initialSize)) }
    var customSize by remember(initial.id) {
        mutableStateOf(
            initialSize?.takeIf { it !in STANDARD_STYLE_SIZES }?.let(::stylePixelSizeDisplay).orEmpty()
        )
    }
    val binding = remember(initial.id) { StylePresetBindingFields(initial) }
    val canSave = !busy && (artistText.isNotBlank() || name.isNotBlank())

    fun fillSize(size: String?) {
        val normalized = normalizeStylePixelSize(size)
        sizeChoice = styleSizeChoice(normalized)
        customSize = if (sizeChoice == STYLE_SIZE_CUSTOM) normalized?.let(::stylePixelSizeDisplay).orEmpty() else ""
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 6.dp)
            .padding(bottom = 16.dp)
            .testTag("style-preset-sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(if (isNew) R.string.style_preset_new else R.string.style_preset_edit),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onDismiss,
                enabled = !busy,
                modifier = Modifier.testTag("style-preset-close")
            ) {
                Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.style_preset_close))
            }
        }
        if (failed) {
            Text(
                stringResource(R.string.style_preset_error_generic),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        // High-frequency group: prompt, name, and single-row aspect size selector.
        PaperInkSectionHeader(title = stringResource(R.string.v140_style_editor_prompt_group))
        PaperInkGroupCard {
            Column(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PaperInkInputField(
                    value = artistText,
                    onValueChange = { artistText = it },
                    enabled = !busy,
                    minLines = 3,
                    maxLines = 5,
                    label = { Text(stringResource(R.string.style_preset_field_artist_merged)) },
                    textStyle = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 18.sp
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("style-preset-field-artist")
                )
                StylePresetAuditBanner(
                    fixedPositive = artistText,
                    negative = negative,
                    capabilities = capabilities,
                    hasStyleRefs = hasStyleRefs,
                    modifier = Modifier.fillMaxWidth()
                )
                PaperInkInputField(
                    value = name,
                    onValueChange = { name = it },
                    enabled = !busy,
                    singleLine = true,
                    label = { Text(stringResource(R.string.style_preset_field_name)) },
                    placeholder = { Text(stringResource(R.string.style_preset_field_name_hint)) },
                    modifier = Modifier.fillMaxWidth().testTag("style-preset-field-name")
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(R.string.style_preset_size_title),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 2.dp)
                    )
                    // 5 pixel-size presets stay on a single horizontally scrollable row.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .testTag("style-preset-size-row"),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StylePresetPill(
                            label = stringResource(R.string.style_preset_size_follow),
                            selected = sizeChoice == STYLE_SIZE_FOLLOW,
                            enabled = !busy,
                            onClick = { sizeChoice = STYLE_SIZE_FOLLOW },
                            modifier = Modifier.testTag("style-preset-size-follow")
                        )
                        StylePresetPill(
                            label = stringResource(R.string.style_preset_size_832x1216),
                            selected = sizeChoice == "832x1216",
                            enabled = !busy,
                            onClick = { sizeChoice = "832x1216" },
                            modifier = Modifier.testTag("style-preset-size-832x1216")
                        )
                        StylePresetPill(
                            label = stringResource(R.string.style_preset_size_1216x832),
                            selected = sizeChoice == "1216x832",
                            enabled = !busy,
                            onClick = { sizeChoice = "1216x832" },
                            modifier = Modifier.testTag("style-preset-size-1216x832")
                        )
                        StylePresetPill(
                            label = stringResource(R.string.style_preset_size_1024x1024),
                            selected = sizeChoice == "1024x1024",
                            enabled = !busy,
                            onClick = { sizeChoice = "1024x1024" },
                            modifier = Modifier.testTag("style-preset-size-1024x1024")
                        )
                        StylePresetPill(
                            label = stringResource(R.string.style_preset_size_custom),
                            selected = sizeChoice == STYLE_SIZE_CUSTOM,
                            enabled = !busy,
                            onClick = { sizeChoice = STYLE_SIZE_CUSTOM },
                            modifier = Modifier.testTag("style-preset-size-custom")
                        )
                    }
                    if (sizeChoice == STYLE_SIZE_CUSTOM) {
                        PaperInkInputField(
                            value = customSize,
                            onValueChange = { customSize = it },
                            enabled = !busy,
                            singleLine = true,
                            placeholder = { Text(stringResource(R.string.style_preset_size_custom_placeholder)) },
                            modifier = Modifier.fillMaxWidth().testTag("style-preset-field-size-custom")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val portrait = stringResource(R.string.style_preset_size_custom_1024x1536)
                            val landscape = stringResource(R.string.style_preset_size_custom_1536x1024)
                            StylePresetPill(
                                label = portrait,
                                selected = normalizeStylePixelSize(customSize) == "1024x1536",
                                enabled = !busy,
                                onClick = { customSize = portrait },
                                modifier = Modifier.testTag("style-preset-size-custom-1024x1536")
                            )
                            StylePresetPill(
                                label = landscape,
                                selected = normalizeStylePixelSize(customSize) == "1536x1024",
                                enabled = !busy,
                                onClick = { customSize = landscape },
                                modifier = Modifier.testTag("style-preset-size-custom-1536x1024")
                            )
                        }
                    }
                }
            }
        }

        // Secondary group kept compact and quiet so the sheet fits cleanly on screen.
        PaperInkSectionHeader(title = stringResource(R.string.v140_style_editor_optional_group))
        PaperInkGroupCard {
            Column(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PaperInkInputField(
                    value = note,
                    onValueChange = { note = it },
                    enabled = !busy,
                    singleLine = true,
                    label = { Text(stringResource(R.string.style_preset_field_note)) },
                    placeholder = { Text(stringResource(R.string.style_preset_field_note_placeholder)) },
                    modifier = Modifier.fillMaxWidth().testTag("style-preset-field-note")
                )
                PaperInkInputField(
                    value = negative,
                    onValueChange = { negative = it },
                    enabled = !busy,
                    minLines = 1,
                    maxLines = 2,
                    label = { Text(stringResource(R.string.style_preset_field_negative_tags)) },
                    placeholder = { Text(stringResource(R.string.style_preset_field_negative_placeholder)) },
                    modifier = Modifier.fillMaxWidth().testTag("style-preset-field-negative")
                )
            }
        }

        // Low-frequency model / sampler / steps / CFG parameters stay collapsed by default.
        StylePresetBindingEditor(
            state = binding,
            enabled = !busy,
            currentDefaults = currentDefaults,
            onSizeFilled = { size -> fillSize(size) },
            modifier = Modifier.fillMaxWidth()
        )

        Button(
            onClick = {
                val cleanedArtist = artistText.trim()
                val resolvedName = name.trim().ifBlank {
                    inferStylePresetName(cleanedArtist, fallback = initial.name)
                }
                val boundSize = when (sizeChoice) {
                    STYLE_SIZE_FOLLOW -> null
                    STYLE_SIZE_CUSTOM -> normalizeStylePixelSize(customSize)
                    else -> normalizeStylePixelSize(sizeChoice)
                }
                val base = initial.copy(
                    name = resolvedName,
                    artistTags = cleanedArtist,
                    styleTags = "",
                    negativeTags = negative.trim(),
                    note = note.trim(),
                    boundSize = boundSize,
                    recommendedAspect = null
                )
                onSave(binding.applyTo(base))
            },
            enabled = canSave,
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("style-preset-save")
        ) {
            Text(
                stringResource(R.string.style_preset_save_style),
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
