package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.StylePresetState
import com.mozhi.reader.core.illustration.vision.StylePresetStore
import com.mozhi.reader.core.illustration.vision.VibeTransferStore
import com.mozhi.reader.core.illustration.vision.composeStylePrompt
import com.mozhi.reader.core.illustration.vision.effectivePixelSize
import com.mozhi.reader.core.illustration.vision.vibeKey
import com.mozhi.reader.feature.illustrationv2.FoldSection
import com.mozhi.reader.ui.theme.isDarkTheme
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lightweight paper-ink art-style preset block: shows the active style for this book
 * with quiet grouped cards, compact one-line model/size summary and one-tap switching.
 */
@Composable
internal fun StylePresetSection(
    bookId: Long,
    store: StylePresetStore,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    currentDefaults: StylePresetSchemeDefaults? = null,
    capabilities: ImageCapabilities? = null,
    onStyleChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var revision by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<StylePreset?>(null) }
    var editingIsNew by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<StylePreset?>(null) }
    val state = remember(bookId, revision) {
        runCatching { store.load() }.getOrNull() ?: StylePresetState()
    }
    val active = state.activeStyleForBook(bookId)
    val hasOverride = state.bookStyleOverrides.containsKey(bookId)
    val globalLabel = stringResource(R.string.style_preset_mode_follow_global)
    val bookLabel = stringResource(R.string.style_preset_mode_book_specific)
    val activeName = active?.let { stylePresetName(it) }
    val summary = if (activeName == null) {
        stringResource(R.string.style_preset_section_summary_none)
    } else {
        stringResource(R.string.style_preset_section_summary, activeName, if (hasOverride) bookLabel else globalLabel)
    }
    val canEdit = enabled && !busy
    val fallbackId = state.presets.firstOrNull()?.id

    fun mutate(action: () -> Unit, onSuccess: () -> Unit = {}) {
        if (!enabled || busy) return
        busy = true
        failed = false
        scope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { action() } }
            if (result.isFailure) failed = true
            busy = false
            revision += 1
            if (result.isSuccess) {
                onSuccess()
                onStyleChanged()
            }
        }
    }

    fun selectPreset(preset: StylePreset) {
        if (hasOverride) mutate({ store.setBookStyle(bookId, preset.id) })
        else mutate({ store.setGlobalStyle(preset.id) })
    }

    FoldSection(
        title = stringResource(R.string.style_preset_section_title),
        summary = summary,
        count = state.presets.size,
        initiallyExpanded = true,
        bordered = false,
        testTag = "center-style-preset-section",
        modifier = modifier
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (failed) CenterBanner(stringResource(R.string.style_preset_error_generic), error = true)
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val trackColor = if (isDarkTheme()) {
                    MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(trackColor)
                        .padding(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PaperInkModePill(
                        label = globalLabel,
                        selected = !hasOverride,
                        enabled = canEdit,
                        onClick = { if (hasOverride) mutate({ store.clearBookStyle(bookId) }) },
                        modifier = Modifier.testTag("style-preset-mode-global")
                    )
                    PaperInkModePill(
                        label = bookLabel,
                        selected = hasOverride,
                        enabled = canEdit,
                        onClick = {
                            if (!hasOverride) {
                                val target = active?.id ?: fallbackId
                                if (target != null) mutate({ store.setBookStyle(bookId, target) })
                            }
                        },
                        modifier = Modifier.testTag("style-preset-mode-book")
                    )
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    enabled = canEdit,
                    onClick = {
                        failed = false
                        editingIsNew = true
                        editing = StylePreset(id = "custom-${UUID.randomUUID()}", name = "", builtIn = false)
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("style-preset-new")
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(
                        stringResource(R.string.style_preset_new),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }

            PaperInkGroupCard {
                state.presets.forEachIndexed { index, preset ->
                    key(preset.id) {
                        val displayName = stylePresetName(preset)
                        val selected = active?.id == preset.id
                        val bindingSummary = stylePresetRowMeta(preset)
                        val promptPreview = stylePresetPromptPreview(preset)
                        val compactLine = bindingSummary.ifBlank { promptPreview }
                        var menu by remember(preset.id) { mutableStateOf(false) }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
                                    else MaterialTheme.colorScheme.surface.copy(alpha = 0f)
                                )
                                .testTag("style-preset-row-${preset.id}")
                                .clickable(enabled = canEdit) { selectPreset(preset) }
                                .padding(start = 6.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected,
                                enabled = canEdit,
                                onClick = { selectPreset(preset) },
                                modifier = Modifier.size(34.dp)
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (selected) {
                                        PaperInkTinyBadge(
                                            label = stringResource(R.string.v140_style_selected_badge)
                                        )
                                    }
                                }
                                if (compactLine.isNotBlank()) {
                                    Text(
                                        compactLine,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.testTag(
                                            if (bindingSummary.isNotBlank()) "style-preset-meta-${preset.id}"
                                            else "style-preset-prompt-${preset.id}"
                                        )
                                    )
                                }
                            }
                            Box {
                                IconButton(
                                    enabled = canEdit,
                                    onClick = { menu = true },
                                    modifier = Modifier.size(34.dp).testTag("style-preset-more-${preset.id}")
                                ) {
                                    Icon(
                                        Icons.Outlined.MoreVert,
                                        contentDescription = stringResource(R.string.style_preset_action_more),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.style_preset_action_edit)) },
                                        onClick = {
                                            menu = false
                                            failed = false
                                            editingIsNew = false
                                            editing = preset
                                        },
                                        modifier = Modifier.testTag("style-preset-edit-${preset.id}")
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.style_preset_action_duplicate)) },
                                        onClick = {
                                            menu = false
                                            val copyName = context.getString(R.string.style_preset_copy_name, displayName)
                                            mutate({ store.duplicatePreset(preset.id, copyName) })
                                        },
                                        modifier = Modifier.testTag("style-preset-duplicate-${preset.id}")
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                stringResource(R.string.style_preset_action_delete),
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        },
                                        onClick = {
                                            menu = false
                                            pendingDelete = preset
                                        },
                                        modifier = Modifier.testTag("style-preset-delete-${preset.id}")
                                    )
                                }
                            }
                        }
                        if (index < state.presets.lastIndex) {
                            PaperInkRowDivider(startIndent = 46.dp)
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(
                    enabled = canEdit,
                    onClick = { failed = false; mutate({ store.restoreDefaultPresets() }) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.testTag("style-preset-restore-defaults")
                ) {
                    Text(
                        stringResource(R.string.style_preset_restore_defaults),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    editing?.let { preset ->
        val hasStyleRefs by produceState(initialValue = false, bookId, preset.id) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    VibeTransferStore(File(context.filesDir, "nai-vision/vibe-transfer-v1.json"))
                        .forBook(bookId)
                        .any { it.enabled && it.vibeKey.isNotBlank() }
                }.getOrDefault(false)
            }
        }
        StylePresetEditorSheet(
            initial = preset,
            isNew = editingIsNew,
            busy = busy,
            failed = failed,
            currentDefaults = currentDefaults,
            capabilities = capabilities,
            hasStyleRefs = hasStyleRefs,
            onDismiss = {
                if (!busy) {
                    editing = null
                    failed = false
                }
            },
            onSave = { updated ->
                mutate(action = { store.savePreset(updated) }, onSuccess = { editing = null })
            }
        )
    }
    pendingDelete?.let { preset ->
        val displayName = stylePresetName(preset)
        AlertDialog(
            onDismissRequest = { if (!busy) pendingDelete = null },
            title = { Text(stringResource(R.string.style_preset_delete_confirm_title)) },
            text = { Text(stringResource(R.string.style_preset_delete_confirm_message, displayName)) },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }, enabled = !busy) {
                    Text(stringResource(R.string.style_preset_cancel))
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        val target = preset.id
                        pendingDelete = null
                        mutate({ store.deletePreset(target) })
                    },
                    modifier = Modifier.testTag("style-preset-delete-confirm")
                ) { Text(stringResource(R.string.style_preset_delete), color = MaterialTheme.colorScheme.error) }
            }
        )
    }
}

/** Row subtitle: a user note wins over the English prompt preview. */
internal fun stylePresetPromptPreview(preset: StylePreset): String =
    preset.note.trim().ifEmpty { composeStylePrompt(preset).trim() }

@Composable
private fun stylePresetRowMeta(preset: StylePreset): String {
    val steps = preset.boundSteps?.let { stringResource(R.string.style_preset_summary_steps, it) }
    val cfg = preset.boundScale?.let { stringResource(R.string.style_preset_summary_cfg, formatStyleScale(it)) }
    val parts = listOfNotNull(
        shortStyleModelName(preset.boundModel),
        stylePixelSizeDisplay(preset.effectivePixelSize()),
        steps,
        cfg
    )
    if (parts.isNotEmpty()) return parts.joinToString(" · ")
    return preset.boundSampler?.trim()?.takeIf { it.isNotEmpty() }.orEmpty()
}
