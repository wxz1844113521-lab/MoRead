package com.mozhi.reader.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.mozhi.reader.core.director.DirectorPresetFile
import com.mozhi.reader.core.director.StDirectorPresetFile
import com.mozhi.reader.feature.illustrationv2.center.CenterBanner
import com.mozhi.reader.feature.illustrationv2.center.DirectorPresetCard
import com.mozhi.reader.feature.illustrationv2.center.DirectorPresetDialog
import com.mozhi.reader.feature.illustrationv2.center.StDirectorPresetSection
import com.mozhi.reader.feature.illustrationv2.center.StPresetImportReviewDialog
import com.mozhi.reader.feature.illustrationv2.center.readImportText
import com.mozhi.reader.ui.components.MoReadBlock
import com.mozhi.reader.ui.components.MoReadRow
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.theme.SemanticSlot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 全局「导演预设与 ST 模板」子页：双预设均可导入、编辑、删除，ST 支持一键停用。 */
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
    onRenameSt: (String, String) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var editingPreset by remember { mutableStateOf<DirectorPreset?>(null) }
    var importingDirector by remember { mutableStateOf(false) }
    var presetImportWarnings by remember { mutableStateOf<String?>(null) }
    var presetSaveError by remember { mutableStateOf<String?>(null) }
    var pendingDeletePreset by remember { mutableStateOf<DirectorPreset?>(null) }
    var pendingStImport by remember { mutableStateOf<StPresetDocument?>(null) }
    var importError by remember { mutableStateOf<String?>(null) }

    val presetPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) coroutineScope.launch {
            runCatching { withContext(Dispatchers.IO) { context.readImportText(uri) } }
                .onSuccess { text ->
                    importError = null
                    runCatching { StPresetImportRouter.parse(text.orEmpty()) }
                        .onSuccess { result ->
                            presetSaveError = null
                            when (result) {
                                is StPresetImportResult.MultiImageTemplate -> {
                                    presetImportWarnings = null
                                    pendingStImport = result.document
                                }
                                is StPresetImportResult.LightweightDirector -> {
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
                .onFailure { importError = it.message ?: context.getString(R.string.st_import_preset_error) }
        }
    }

    val activeDirector = if (directorFile.followModelType) null else
        directorFile.presets.firstOrNull { it.id == directorFile.activePresetId }

    Column(
        modifier = Modifier.fillMaxWidth().testTag("image-gen-director-page-content"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        notice?.takeIf(String::isNotBlank)?.let { CenterBanner(it, error = noticeIsError) }
        importError?.let { CenterBanner(it, error = true) }
        CenterBanner(stringResource(R.string.v139_director_execution_hint), error = false)

        MoReadSection(
            title = stringResource(R.string.v134_director_import_title),
            icon = Icons.Outlined.Description,
            tone = SemanticSlot.KNOWLEDGE,
            footer = stringResource(R.string.v134_director_import_desc)
        ) {
            MoReadRow(
                icon = Icons.Outlined.Description,
                title = stringResource(R.string.v134_director_import_action),
                onClick = if (!busy) {
                    {
                        importError = null
                        presetPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
                    }
                } else null,
                modifier = Modifier.testTag("global-director-import")
            )
        }

        MoReadSection(tone = SemanticSlot.KNOWLEDGE, modifier = Modifier.testTag("global-director-single-section")) {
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
                    onDeletePreset = { pendingDeletePreset = it }
                )
            }
        }

        MoReadSection(tone = SemanticSlot.KNOWLEDGE, modifier = Modifier.testTag("global-director-st-section")) {
            MoReadBlock {
                StDirectorPresetSection(
                    presets = stFile.presets,
                    activeId = stFile.activePresetId,
                    busy = busy,
                    error = null,
                    onImport = {
                        importError = null
                        presetPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
                    },
                    onSelect = { id -> onSelectSt(id) },
                    onRun = {},
                    onSavePreset = onSaveSt,
                    onDeletePreset = onDeleteSt,
                    onRenamePreset = onRenameSt,
                    onDisable = { onSelectSt(null) },
                    showRun = false
                )
            }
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
