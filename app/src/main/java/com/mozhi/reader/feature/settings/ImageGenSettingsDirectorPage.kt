package com.mozhi.reader.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.imports.StPresetImportResult
import com.mozhi.reader.ai.imports.StPresetImportRouter
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.ai.stpreset.StPresetExport
import com.mozhi.reader.ai.stpreset.StPresetQuickControlApplier
import com.mozhi.reader.core.director.DirectorPresetFile
import com.mozhi.reader.core.director.StDirectorPresetFile
import com.mozhi.reader.feature.illustrationv2.center.CenterBanner
import com.mozhi.reader.feature.illustrationv2.center.DirectorPresetCard
import com.mozhi.reader.feature.illustrationv2.center.DirectorPresetDialog
import com.mozhi.reader.feature.illustrationv2.center.PendingPresetImport
import com.mozhi.reader.feature.illustrationv2.center.PresetImportConfirmDialog
import com.mozhi.reader.feature.illustrationv2.center.StPresetEditorDialog
import com.mozhi.reader.feature.illustrationv2.center.StPresetImportReviewDialog
import com.mozhi.reader.feature.illustrationv2.center.readImportDisplayName
import com.mozhi.reader.feature.illustrationv2.center.readImportText
import com.mozhi.reader.ui.components.MoReadBlock
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.MoReadWheelOption
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet
import com.mozhi.reader.ui.theme.SemanticSlot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 全局「导演预设与 ST 模板」子页：顶部二段切换单图导演 / 整章多图，导入先预判再手动确认。 */
@Composable
internal fun GlobalDirectorPresetPageContent(
    directorFile: DirectorPresetFile,
    stFile: StDirectorPresetFile,
    busy: Boolean,
    notice: String?,
    noticeIsError: Boolean,
    onFollowModel: (Boolean) -> Unit,
    onSelectDirector: (String?) -> Unit,
    onSaveDirector: (DirectorPreset) -> Unit,
    onImportDirector: (DirectorPreset) -> Unit,
    onDuplicateDirector: (DirectorPreset) -> Unit,
    onDeleteDirector: (String) -> Unit,
    onSelectSt: (String?) -> Unit,
    onSaveSt: (StPresetDocument) -> Unit,
    onImportSt: (StPresetDocument) -> Unit,
    onDeleteSt: (String) -> Unit,
    onRenameSt: (String, String) -> Unit,
    onHideBuiltInDirector: ((String) -> Unit)? = null,
    importTriggerTick: Int = 0
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var selectedTab by remember { mutableStateOf(DirectorSettingsTab.SINGLE) }
    var editingPreset by remember { mutableStateOf<DirectorPreset?>(null) }
    var importingDirector by remember { mutableStateOf(false) }
    var presetImportWarnings by remember { mutableStateOf<String?>(null) }
    var presetSaveError by remember { mutableStateOf<String?>(null) }
    var pendingDeletePreset by remember { mutableStateOf<DirectorPreset?>(null) }
    var pendingImport by remember { mutableStateOf<PendingPresetImport?>(null) }
    var pendingStImport by remember { mutableStateOf<StPresetDocument?>(null) }
    var editingStPresetId by remember { mutableStateOf<String?>(null) }
    var snapshotPickerSt by remember { mutableStateOf<StPresetDocument?>(null) }
    var pendingRenameSt by remember { mutableStateOf<StPresetDocument?>(null) }
    var pendingDeleteSt by remember { mutableStateOf<StPresetDocument?>(null) }
    var pendingExportSt by remember { mutableStateOf<StPresetDocument?>(null) }
    var exportStatus by remember { mutableStateOf<String?>(null) }
    var importError by remember { mutableStateOf<String?>(null) }
    val exportSuccess = stringResource(R.string.st_manager_export_success)
    val exportFailed = stringResource(R.string.st_manager_export_failed)
    val defaultImportName = stringResource(R.string.dual_director_import_action)

    val presetPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) coroutineScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val raw = context.readImportText(uri).orEmpty()
                    val fallback = context.readImportDisplayName(uri, defaultImportName)
                    raw to fallback
                }
            }.onSuccess { (raw, fallback) ->
                importError = null
                runCatching { StPresetImportRouter.suggestImportPreview(raw, fallback) }
                    .onSuccess { suggestion ->
                        pendingImport = PendingPresetImport(raw, fallback, suggestion)
                    }
                    .onFailure { importError = it.message ?: context.getString(R.string.st_import_preset_error) }
            }.onFailure { importError = it.message ?: context.getString(R.string.st_import_preset_error) }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val document = pendingExportSt
        pendingExportSt = null
        if (uri != null && document != null) {
            coroutineScope.launch(Dispatchers.IO) {
                runCatching {
                    requireNotNull(context.contentResolver.openOutputStream(uri)).use { output ->
                        output.write(StPresetExport.toJson(document).toByteArray(Charsets.UTF_8))
                    }
                }.onSuccess { exportStatus = exportSuccess }
                    .onFailure { failure ->
                        exportStatus = exportFailed.format(failure.message ?: failure.javaClass.simpleName)
                    }
            }
        }
    }

    LaunchedEffect(importTriggerTick) {
        if (importTriggerTick > 0 && !busy) {
            importError = null
            presetPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
        }
    }

    val activeDirector = if (directorFile.followModelType) null else
        directorFile.presets.firstOrNull { it.id == directorFile.activePresetId }

    Column(
        modifier = Modifier.fillMaxWidth().testTag("image-gen-director-page-content"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        DirectorSegmentedSwitcher(
            selectedTab = selectedTab,
            onSelect = { selectedTab = it }
        )
        notice?.takeIf(String::isNotBlank)?.let { CenterBanner(it, error = noticeIsError) }
        importError?.let { CenterBanner(it, error = true) }
        exportStatus?.let { CenterBanner(it, error = false) }

        when (selectedTab) {
            DirectorSettingsTab.SINGLE -> {
                MoReadSection(
                    tone = SemanticSlot.KNOWLEDGE,
                    modifier = Modifier.testTag("global-director-single-section")
                ) {
                    MoReadBlock {
                        DirectorPresetCard(
                            directorName = activeDirector?.name.orEmpty(),
                            presets = directorFile.presets,
                            activePresetId = directorFile.activePresetId,
                            followModelType = directorFile.followModelType,
                            busy = busy,
                            onFollowModel = onFollowModel,
                            onSelectPreset = { id -> onSelectDirector(id) },
                            onEditPreset = {
                                presetSaveError = null
                                presetImportWarnings = null
                                importingDirector = false
                                editingPreset = it
                            },
                            onDuplicatePreset = { preset ->
                                presetSaveError = null
                                onDuplicateDirector(preset)
                            },
                            onDeletePreset = { pendingDeletePreset = it },
                            onHideBuiltInPreset = onHideBuiltInDirector?.let { hide -> { preset -> hide(preset.id) } }
                        )
                    }
                }
            }
            DirectorSettingsTab.MULTI_ST -> {
                GlobalStPresetFlatSection(
                    presets = stFile.presets,
                    activeId = stFile.activePresetId,
                    busy = busy,
                    onSelect = onSelectSt,
                    onEditEntries = { doc -> editingStPresetId = doc.id },
                    onRename = { doc -> pendingRenameSt = doc },
                    onExport = { doc ->
                        pendingExportSt = doc
                        exportLauncher.launch(StPresetExport.suggestedFileName(doc))
                    },
                    onDelete = { doc -> pendingDeleteSt = doc },
                    onQuickSwitchSnapshot = { doc -> snapshotPickerSt = doc }
                )
            }
        }
    }

    pendingImport?.let { draft ->
        PresetImportConfirmDialog(
            suggestion = draft.suggestion,
            busy = busy,
            onDismiss = { if (!busy) pendingImport = null },
            onConfirm = { chosenKind ->
                pendingImport = null
                importError = null
                runCatching { StPresetImportRouter.parseAs(draft.rawText, chosenKind, draft.fallbackName) }
                    .onSuccess { result ->
                        presetSaveError = null
                        when (result) {
                            is StPresetImportResult.MultiImageTemplate -> {
                                selectedTab = DirectorSettingsTab.MULTI_ST
                                presetImportWarnings = null
                                pendingStImport = result.document
                            }
                            is StPresetImportResult.LightweightDirector -> {
                                selectedTab = DirectorSettingsTab.SINGLE
                                val routeNotice = context.getString(R.string.st_import_route_lightweight_title) + "\n" +
                                    context.getString(R.string.st_import_route_lightweight_desc)
                                val warningText = result.preview.warnings.takeIf { it.isNotEmpty() }?.joinToString("\n")
                                presetImportWarnings = listOfNotNull(routeNotice, warningText).joinToString("\n")
                                importingDirector = true
                                editingPreset = result.preview.preset
                            }
                        }
                    }
                    .onFailure { importError = it.message ?: context.getString(R.string.st_import_preset_error) }
            }
        )
    }

    editingStPresetId?.let { initialId ->
        StPresetEditorDialog(
            presets = stFile.presets,
            activePresetId = stFile.activePresetId,
            busy = busy,
            error = null,
            onDismiss = { if (!busy) editingStPresetId = null },
            onSelectPreset = { id -> onSelectSt(id) },
            onSavePreset = { doc -> onSaveSt(doc); editingStPresetId = null },
            onDeletePreset = { id -> onDeleteSt(id); editingStPresetId = null },
            onRenamePreset = onRenameSt,
            onExportPreset = { doc ->
                pendingExportSt = doc
                exportLauncher.launch(StPresetExport.suggestedFileName(doc))
            },
            onImportPreset = {
                editingStPresetId = null
                importError = null
                presetPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
            },
            initialSelectedId = initialId
        )
    }

    pendingRenameSt?.let { target ->
        GlobalStRenameDialog(
            target = target,
            busy = busy,
            onDismiss = { if (!busy) pendingRenameSt = null },
            onConfirm = { newName ->
                pendingRenameSt = null
                onRenameSt(target.id, newName)
            }
        )
    }

    pendingDeleteSt?.let { target ->
        GlobalStDeleteDialog(
            target = target,
            busy = busy,
            onDismiss = { if (!busy) pendingDeleteSt = null },
            onConfirm = {
                pendingDeleteSt = null
                onDeleteSt(target.id)
            }
        )
    }

    snapshotPickerSt?.let { target ->
        if (target.snapshots.isNotEmpty()) {
            val matchedId = StPresetQuickControlApplier.findMatchedSnapshotId(target)
            val selectedIdx = target.snapshots.indexOfFirst { it.id == matchedId }.coerceAtLeast(0)
            val options = target.snapshots.mapIndexed { idx, snap ->
                MoReadWheelOption(
                    value = idx,
                    label = snap.name,
                    subtitle = stringResource(
                        R.string.st_quick_snapshot_summary_entries,
                        snap.enabledEntryIds.size,
                        snap.variableOverrides.size
                    )
                )
            }
            MoReadWheelPickerSheet(
                title = stringResource(R.string.st_quick_snapshot_picker_title),
                options = options,
                selectedValue = selectedIdx,
                hint = stringResource(R.string.st_quick_snapshot_picker_hint),
                onDismiss = { if (!busy) snapshotPickerSt = null },
                onConfirm = { idx ->
                    val chosen = target.snapshots.getOrNull(idx)
                    snapshotPickerSt = null
                    if (chosen != null) {
                        onSaveSt(StPresetQuickControlApplier.applySnapshot(target, chosen.id))
                    }
                }
            )
        } else {
            snapshotPickerSt = null
        }
    }

    editingPreset?.let { preset ->
        DirectorPresetDialog(
            preset = preset,
            busy = busy,
            error = presetSaveError,
            notice = presetImportWarnings,
            onDismiss = {
                if (!busy) {
                    editingPreset = null
                    importingDirector = false
                }
            },
            onSave = { updated ->
                presetSaveError = null
                editingPreset = null
                if (importingDirector) {
                    importingDirector = false
                    onImportDirector(updated)
                } else {
                    onSaveDirector(updated)
                }
            }
        )
    }
    pendingStImport?.let { document ->
        StPresetImportReviewDialog(
            document = document,
            busy = busy,
            error = null,
            onDismiss = { if (!busy) pendingStImport = null },
            onConfirm = { onImportSt(document); pendingStImport = null }
        )
    }
    pendingDeletePreset?.let { preset ->
        AlertDialog(
            onDismissRequest = { if (!busy) pendingDeletePreset = null },
            title = { Text(stringResource(R.string.v134_director_delete_title)) },
            text = { Text(stringResource(R.string.v134_director_delete_message, preset.name)) },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { pendingDeletePreset = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        pendingDeletePreset = null
                        onDeleteDirector(preset.id)
                    },
                    modifier = Modifier.testTag("global-director-delete-confirm")
                ) { Text(stringResource(R.string.v134_director_delete_confirm), color = MaterialTheme.colorScheme.error) }
            }
        )
    }
}
