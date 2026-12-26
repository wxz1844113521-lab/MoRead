package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.mozhi.reader.R
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.stpreset.StPresetDocument

/**
 * 设定集页的对话框宿主：把状态留在页面，弹窗集中到独立文件，便于页面主体瘦身。
 */
@Composable
internal fun LoreSectionDialogs(
    bookId: Long,
    entries: List<LoreEntry>,
    busy: Boolean,
    editingLore: LoreEntry?,
    loreSaveError: String?,
    editingPreset: DirectorPreset?,
    presetSaveError: String?,
    presetImportWarnings: String?,
    pendingStImport: StPresetDocument?,
    worldbookSource: String?,
    worldbookFileName: String = "",
    pendingDeletePreset: DirectorPreset?,
    pendingDelete: LoreEntry?,
    onDismissDeletePreset: () -> Unit,
    onConfirmDeletePreset: (DirectorPreset) -> Unit,
    onDismissEditingLore: () -> Unit,
    onSaveLore: (LoreEntry) -> Unit,
    onDismissEditingPreset: () -> Unit,
    onSavePreset: (DirectorPreset) -> Unit,
    onDismissStImport: () -> Unit,
    onConfirmStImport: (StPresetDocument) -> Unit,
    onDismissWorldbook: () -> Unit,
    onImportWorldbook: (List<LoreEntry>) -> Unit,
    onImportWorldbookPayload: ((WorldbookImportPayload) -> Unit)? = null,
    onDismissDeleteLore: () -> Unit,
    onConfirmDeleteLore: (LoreEntry) -> Unit
) {
    pendingDeletePreset?.let { preset ->
        AlertDialog(
            onDismissRequest = { if (!busy) onDismissDeletePreset() },
            title = { Text(stringResource(R.string.i18n_cleanup_delete_director_preset_title, preset.name)) },
            text = { Text(stringResource(R.string.i18n_cleanup_delete_director_preset_message)) },
            confirmButton = {
                TextButton(enabled = !busy, onClick = { onConfirmDeletePreset(preset) },
                    modifier = Modifier.testTag("director-preset-delete-confirm")) {
                    Text(stringResource(R.string.visual_lore_delete_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = onDismissDeletePreset) { Text(stringResource(R.string.common_cancel)) }
            }
        )
    }

    editingLore?.let { entry ->
        LoreEntryDialog(
            entry = entry,
            isNew = entries.none { it.id == entry.id },
            currentBookId = bookId,
            busy = busy,
            error = loreSaveError,
            onDismiss = onDismissEditingLore,
            onSave = onSaveLore
        )
    }

    editingPreset?.let { preset ->
        DirectorPresetDialog(
            preset = preset,
            busy = busy,
            error = presetSaveError,
            notice = presetImportWarnings,
            onDismiss = onDismissEditingPreset,
            onSave = onSavePreset
        )
    }

    pendingStImport?.let { document ->
        StPresetImportReviewDialog(
            document = document,
            busy = busy,
            error = null,
            onDismiss = onDismissStImport,
            onConfirm = { onConfirmStImport(document) }
        )
    }

    worldbookSource?.let { source ->
        StWorldbookImportDialog(
            source = source,
            bookId = bookId,
            busy = busy,
            defaultWorldbookName = worldbookFileName,
            onDismiss = onDismissWorldbook,
            onImport = onImportWorldbook,
            onImportWorldbook = onImportWorldbookPayload
        )
    }

    pendingDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { if (!busy) onDismissDeleteLore() },
            title = { Text(stringResource(R.string.visual_lore_delete_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.visual_lore_delete_message,
                        entry.title.ifBlank { stringResource(R.string.visual_lore_unnamed) }
                    )
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = { onConfirmDeleteLore(entry) },
                    modifier = Modifier.testTag("lore-delete-confirm")
                ) {
                    Text(stringResource(R.string.visual_lore_delete_confirm))
                }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = onDismissDeleteLore) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }
}