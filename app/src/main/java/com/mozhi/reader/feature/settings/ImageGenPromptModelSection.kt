package com.mozhi.reader.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.director.DirectorPresetFile
import com.mozhi.reader.core.media.ChapterNsfwMode
import com.mozhi.reader.core.media.UncensoredPromptSettings
import com.mozhi.reader.ui.components.MoReadRow
import com.mozhi.reader.ui.components.MoReadRowDivider
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.MoReadSwitchRow
import com.mozhi.reader.ui.theme.SemanticSlot

data class PromptModelOption(
    val providerId: Long,
    val providerName: String,
    val modelName: String,
    val modelId: Long = 0L
)

/**
 * Image-gen settings section showing the regular prompt model alongside the dedicated uncensored
 * prompt model (NSFW), auto-fallback toggle on ContentFiltered, and NSFW director preset selector.
 */
@Composable
fun ImageGenPromptModelSection(
    regularModelLabel: String,
    uncensoredSettings: UncensoredPromptSettings,
    availableModels: List<PromptModelOption>,
    directorFile: DirectorPresetFile,
    onSelectUncensoredModel: (Long?, String) -> Unit,
    onToggleAutoFallback: (Boolean) -> Unit,
    onSelectNsfwDirectorPreset: (String?) -> Unit,
    onSelectChapterNsfwMode: (ChapterNsfwMode) -> Unit = {},
    onClickRegularModel: () -> Unit = {},
    regularProviderId: Long? = null,
    regularModelName: String = "",
    onSelectRegularModel: ((modelId: Long?, providerId: Long?, modelName: String) -> Unit)? = null
) {
    var showRegularModelPicker by remember { mutableStateOf(false) }
    var showModelPicker by remember { mutableStateOf(false) }
    var showDirectorPicker by remember { mutableStateOf(false) }
    var showChapterNsfwPicker by remember { mutableStateOf(false) }

    val uncensoredLabel = if (uncensoredSettings.isConfigured) {
        val provider = availableModels.firstOrNull {
            it.providerId == uncensoredSettings.uncensoredProviderId &&
                it.modelName == uncensoredSettings.uncensoredModelName
        }?.providerName
        if (provider != null) "$provider · ${uncensoredSettings.uncensoredModelName}"
        else uncensoredSettings.uncensoredModelName
    } else {
        stringResource(R.string.v139_settings_prompt_uncensored_unset)
    }

    val nsfwDirectorLabel = uncensoredSettings.nsfwDirectorPresetId?.let { id ->
        directorFile.presets.firstOrNull { it.id == id }?.name
    } ?: stringResource(R.string.v139_settings_nsfw_director_follow)

    val chapterNsfwLabel = when (uncensoredSettings.chapterNsfwMode) {
        ChapterNsfwMode.AUTO_DETECT -> stringResource(R.string.v139_settings_chapter_nsfw_auto)
        ChapterNsfwMode.ALWAYS_ON -> stringResource(R.string.v139_settings_chapter_nsfw_always)
        ChapterNsfwMode.OFF -> stringResource(R.string.v139_settings_chapter_nsfw_off)
    }

    Column(
        modifier = Modifier.fillMaxWidth().testTag("image-gen-prompt-model-section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        MoReadSection(
            title = stringResource(R.string.v139_settings_prompt_section),
            icon = Icons.Outlined.Psychology,
            tone = SemanticSlot.AI
        ) {
            MoReadRow(
                icon = Icons.Outlined.AutoAwesome,
                title = stringResource(R.string.v139_settings_prompt_regular_title),
                subtitle = regularModelLabel.ifBlank {
                    stringResource(R.string.v139_settings_prompt_regular_sub)
                },
                onClick = {
                    if (onSelectRegularModel != null) showRegularModelPicker = true
                    else onClickRegularModel()
                },
                modifier = Modifier.testTag("settings-regular-prompt-model-row")
            )
            MoReadRowDivider()
            MoReadRow(
                icon = Icons.Outlined.Shield,
                title = stringResource(R.string.v139_settings_prompt_uncensored_title),
                subtitle = uncensoredLabel,
                onClick = { showModelPicker = true },
                modifier = Modifier.testTag("settings-uncensored-model-row")
            )
            MoReadRowDivider()
            MoReadSwitchRow(
                icon = Icons.Outlined.AutoAwesome,
                title = stringResource(R.string.v139_settings_prompt_fallback_title),
                subtitle = stringResource(R.string.v139_settings_prompt_fallback_sub),
                checked = uncensoredSettings.autoFallbackOnContentFilter,
                onCheckedChange = onToggleAutoFallback,
                modifier = Modifier.testTag("settings-uncensored-fallback-switch")
            )
            MoReadRowDivider()
            MoReadRow(
                icon = Icons.Outlined.Psychology,
                title = stringResource(R.string.v139_settings_nsfw_director_title),
                subtitle = nsfwDirectorLabel,
                onClick = { showDirectorPicker = true },
                modifier = Modifier.testTag("settings-nsfw-director-row")
            )
            MoReadRowDivider()
            MoReadRow(
                icon = Icons.Outlined.Shield,
                title = stringResource(R.string.v139_settings_chapter_nsfw_title),
                subtitle = chapterNsfwLabel,
                onClick = { showChapterNsfwPicker = true },
                modifier = Modifier.testTag("settings-chapter-nsfw-mode-row")
            )
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(R.string.v139_settings_routing_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
    }

    if (showRegularModelPicker && onSelectRegularModel != null) {
        AlertDialog(
            onDismissRequest = { showRegularModelPicker = false },
            title = { Text(stringResource(R.string.v139_settings_prompt_regular_title)) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    availableModels.forEach { option ->
                        val selected = option.providerId == regularProviderId && option.modelName == regularModelName
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectRegularModel(option.modelId.takeIf { it > 0L }, option.providerId, option.modelName)
                                    showRegularModelPicker = false
                                }
                                .padding(vertical = 8.dp)
                                .testTag("settings-regular-model-option-${option.modelName}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(option.modelName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(option.providerName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (selected) Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSelectRegularModel(null, null, "")
                    showRegularModelPicker = false
                }) { Text(stringResource(R.string.v139_settings_clear_model)) }
            },
            dismissButton = {
                TextButton(onClick = { showRegularModelPicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showModelPicker) {
        AlertDialog(
            onDismissRequest = { showModelPicker = false },
            title = { Text(stringResource(R.string.v139_settings_pick_model_title)) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    availableModels.forEach { option ->
                        val selected = option.providerId == uncensoredSettings.uncensoredProviderId &&
                            option.modelName == uncensoredSettings.uncensoredModelName
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectUncensoredModel(option.providerId, option.modelName)
                                    showModelPicker = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(option.modelName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(option.providerName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (selected) Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSelectUncensoredModel(null, "")
                    showModelPicker = false
                }) { Text(stringResource(R.string.v139_settings_clear_model)) }
            },
            dismissButton = {
                TextButton(onClick = { showModelPicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showDirectorPicker) {
        AlertDialog(
            onDismissRequest = { showDirectorPicker = false },
            title = { Text(stringResource(R.string.v139_settings_nsfw_director_title)) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelectNsfwDirectorPreset(null)
                                showDirectorPicker = false
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(stringResource(R.string.v139_settings_nsfw_director_follow), style = MaterialTheme.typography.bodyMedium)
                        if (uncensoredSettings.nsfwDirectorPresetId == null) {
                            Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    directorFile.presets.forEach { preset ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectNsfwDirectorPreset(preset.id)
                                    showDirectorPicker = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(preset.name, style = MaterialTheme.typography.bodyMedium)
                            if (uncensoredSettings.nsfwDirectorPresetId == preset.id) {
                                Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDirectorPicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showChapterNsfwPicker) {
        val options = listOf(
            Triple(
                ChapterNsfwMode.AUTO_DETECT,
                stringResource(R.string.v139_settings_chapter_nsfw_auto),
                stringResource(R.string.v139_settings_chapter_nsfw_auto_desc)
            ),
            Triple(
                ChapterNsfwMode.ALWAYS_ON,
                stringResource(R.string.v139_settings_chapter_nsfw_always),
                stringResource(R.string.v139_settings_chapter_nsfw_always_desc)
            ),
            Triple(
                ChapterNsfwMode.OFF,
                stringResource(R.string.v139_settings_chapter_nsfw_off),
                stringResource(R.string.v139_settings_chapter_nsfw_off_desc)
            )
        )
        AlertDialog(
            onDismissRequest = { showChapterNsfwPicker = false },
            title = { Text(stringResource(R.string.v139_settings_chapter_nsfw_title)) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    options.forEach { (mode, label, desc) ->
                        val selected = uncensoredSettings.chapterNsfwMode == mode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectChapterNsfwMode(mode)
                                    showChapterNsfwPicker = false
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (selected) Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showChapterNsfwPicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
