package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.StylePresetState
import com.mozhi.reader.core.illustration.vision.StylePresetStore
import com.mozhi.reader.feature.illustrationv2.FoldSection
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lightweight art-style preset block on the lore page: shows the active style for this book,
 * supports one-tap switching (global default or per-book override) and custom preset dialogs.
 */
@Composable
internal fun StylePresetSection(
    bookId: Long,
    store: StylePresetStore,
    enabled: Boolean,
    modifier: Modifier = Modifier,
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
        testTag = "center-style-preset-section",
        modifier = modifier
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.style_preset_section_desc),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (failed) CenterBanner(stringResource(R.string.style_preset_error_generic), error = true)
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = !hasOverride,
                    enabled = canEdit,
                    onClick = { if (hasOverride) mutate({ store.clearBookStyle(bookId) }) },
                    label = { Text(stringResource(R.string.style_preset_mode_follow_global)) },
                    modifier = Modifier.testTag("style-preset-mode-global")
                )
                FilterChip(
                    selected = hasOverride,
                    enabled = canEdit,
                    onClick = {
                        if (!hasOverride) {
                            val target = active?.id ?: fallbackId
                            if (target != null) mutate({ store.setBookStyle(bookId, target) })
                        }
                    },
                    label = { Text(stringResource(R.string.style_preset_mode_book_specific)) },
                    modifier = Modifier.testTag("style-preset-mode-book")
                )
                Box(Modifier.weight(1f))
                TextButton(
                    enabled = canEdit,
                    onClick = {
                        failed = false
                        editingIsNew = true
                        editing = StylePreset(id = "custom-${UUID.randomUUID()}", name = "", builtIn = false)
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.testTag("style-preset-new")
                ) { Text(stringResource(R.string.style_preset_new), style = MaterialTheme.typography.labelMedium) }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
            state.presets.forEach { preset ->
                key(preset.id) {
                    val displayName = stylePresetName(preset)
                    var menu by remember(preset.id) { mutableStateOf(false) }
                    val selected = active?.id == preset.id
                    Row(
                        Modifier.fillMaxWidth().testTag("style-preset-row-${preset.id}")
                            .clickable(enabled = canEdit) { selectPreset(preset) }
                            .padding(vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selected,
                            enabled = canEdit,
                            onClick = { selectPreset(preset) },
                            modifier = Modifier.size(34.dp)
                        )
                        Column(Modifier.weight(1f).padding(start = 4.dp)) {
                            Text(
                                displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val tagsPreview = listOf(preset.artistTags, preset.styleTags)
                                .filter(String::isNotBlank).joinToString(", ")
                            if (tagsPreview.isNotBlank()) {
                                Text(
                                    tagsPreview,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Box {
                            IconButton(
                                enabled = canEdit,
                                onClick = { menu = true },
                                modifier = Modifier.size(36.dp).testTag("style-preset-more-${preset.id}")
                            ) {
                                Icon(
                                    Icons.Outlined.MoreVert,
                                    contentDescription = stringResource(R.string.style_preset_action_more),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                if (!preset.builtIn) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.style_preset_edit)) },
                                        onClick = {
                                            menu = false
                                            failed = false
                                            editingIsNew = false
                                            editing = preset
                                        },
                                        modifier = Modifier.testTag("style-preset-edit-${preset.id}")
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.style_preset_duplicate)) },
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
                                            stringResource(
                                                if (preset.builtIn) R.string.style_preset_builtin_cannot_delete
                                                else R.string.style_preset_delete
                                            ),
                                            color = if (preset.builtIn) MaterialTheme.colorScheme.onSurfaceVariant
                                            else MaterialTheme.colorScheme.error
                                        )
                                    },
                                    enabled = !preset.builtIn,
                                    onClick = {
                                        menu = false
                                        pendingDelete = preset
                                    },
                                    modifier = Modifier.testTag("style-preset-delete-${preset.id}")
                                )
                            }
                        }
                    }
                }
            }
            Text(
                stringResource(R.string.style_preset_builtin_notice),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    editing?.let { preset ->
        StylePresetEditorDialog(
            initial = preset,
            isNew = editingIsNew,
            busy = busy,
            failed = failed,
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

@Composable
private fun StylePresetEditorDialog(
    initial: StylePreset,
    isNew: Boolean,
    busy: Boolean,
    failed: Boolean,
    onDismiss: () -> Unit,
    onSave: (StylePreset) -> Unit
) {
    var name by remember(initial.id) { mutableStateOf(initial.name) }
    var artistTags by remember(initial.id) { mutableStateOf(initial.artistTags) }
    var styleTags by remember(initial.id) { mutableStateOf(initial.styleTags) }
    var negativeTags by remember(initial.id) { mutableStateOf(initial.negativeTags) }
    var aspect by remember(initial.id) { mutableStateOf(initial.recommendedAspect.orEmpty()) }
    val canSave = !busy && name.isNotBlank()

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = {
            Text(stringResource(if (isNew) R.string.style_preset_new_title else R.string.style_preset_edit_title))
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (failed) {
                    Text(
                        stringResource(R.string.style_preset_error_generic),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, enabled = !busy, singleLine = true,
                    label = { Text(stringResource(R.string.style_preset_field_name)) },
                    modifier = Modifier.fillMaxWidth().testTag("style-preset-field-name")
                )
                OutlinedTextField(
                    value = artistTags, onValueChange = { artistTags = it }, enabled = !busy, minLines = 2,
                    label = { Text(stringResource(R.string.style_preset_field_artist_tags)) },
                    modifier = Modifier.fillMaxWidth().testTag("style-preset-field-artist")
                )
                OutlinedTextField(
                    value = styleTags, onValueChange = { styleTags = it }, enabled = !busy, minLines = 2,
                    label = { Text(stringResource(R.string.style_preset_field_style_tags)) },
                    modifier = Modifier.fillMaxWidth().testTag("style-preset-field-style")
                )
                OutlinedTextField(
                    value = negativeTags, onValueChange = { negativeTags = it }, enabled = !busy, minLines = 2,
                    label = { Text(stringResource(R.string.style_preset_field_negative_tags)) },
                    modifier = Modifier.fillMaxWidth().testTag("style-preset-field-negative")
                )
                OutlinedTextField(
                    value = aspect, onValueChange = { aspect = it }, enabled = !busy, singleLine = true,
                    label = { Text(stringResource(R.string.style_preset_field_aspect)) },
                    modifier = Modifier.fillMaxWidth().testTag("style-preset-field-aspect")
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.style_preset_cancel)) }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(initial.copy(
                        name = name,
                        artistTags = artistTags,
                        styleTags = styleTags,
                        negativeTags = negativeTags,
                        recommendedAspect = aspect.trim().takeIf { it.isNotEmpty() },
                        builtIn = false
                    ))
                },
                enabled = canSave,
                modifier = Modifier.testTag("style-preset-save")
            ) { Text(stringResource(R.string.style_preset_save)) }
        }
    )
}

@Composable
private fun stylePresetName(preset: StylePreset): String =
    builtInStyleNameRes(preset.id)?.let { stringResource(it) } ?: preset.name

private fun builtInStyleNameRes(id: String): Int? = when (id) {
    "builtin-ink-xianxia" -> R.string.style_preset_builtin_ink_xianxia_name
    "builtin-anime-impasto" -> R.string.style_preset_builtin_anime_impasto_name
    "builtin-cinematic-realism" -> R.string.style_preset_builtin_cinematic_realism_name
    "builtin-cyber-neon" -> R.string.style_preset_builtin_cyber_neon_name
    else -> null
}