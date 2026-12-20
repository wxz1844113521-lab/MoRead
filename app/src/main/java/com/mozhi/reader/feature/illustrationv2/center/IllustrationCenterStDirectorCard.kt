package com.mozhi.reader.feature.illustrationv2.center

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.ai.stpreset.StPresetExport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 整章多图模板（ST）分组：展示当前 ST 预设与启用条数，提供「管理预设」、
 * 「规划整章多图」与激活态下的一键「停用」。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StDirectorPresetCard(
    presets: List<StPresetDocument>,
    activeId: String?,
    busy: Boolean,
    onRun: () -> Unit,
    onManage: () -> Unit,
    onDisable: () -> Unit = {},
    showRun: Boolean = true
) {
    val active = presets.firstOrNull { it.id == activeId }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(stringResource(R.string.dual_director_st_title), style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.dual_director_st_desc), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            if (active == null) stringResource(R.string.st_director_none)
            else "${active.name} · ${stringResource(R.string.st_director_entries, active.enabledEntries.size, active.entries.size)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("st-director-active-name")
        )
        if (presets.isEmpty()) {
            Text(stringResource(R.string.st_manager_empty), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onManage, enabled = !busy,
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier.height(38.dp).testTag("st-director-manage")) {
                Text(stringResource(R.string.st_manager_manage), style = MaterialTheme.typography.labelMedium)
            }
            if (showRun) {
                FilledTonalButton(onClick = onRun, enabled = !busy && active != null,
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    modifier = Modifier.height(38.dp).testTag("st-director-run")) {
                    Text(stringResource(R.string.st_director_run), style = MaterialTheme.typography.labelMedium)
                }
            }
            if (active != null) {
                OutlinedButton(onClick = onDisable, enabled = !busy,
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    modifier = Modifier.height(38.dp).testTag("st-director-disable")) {
                    Text(stringResource(R.string.v134_st_director_disable), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

/**
 * 对外暴露的预设管理区块：包装精简卡片，接入编辑器对话框与 JSON 导出。
 */
@Composable
internal fun StDirectorPresetSection(
    presets: List<StPresetDocument>,
    activeId: String?,
    busy: Boolean,
    error: String?,
    onImport: () -> Unit,
    onSelect: (String) -> Unit,
    onRun: () -> Unit,
    onSavePreset: (StPresetDocument) -> Unit,
    onDeletePreset: (String) -> Unit,
    onRenamePreset: (String, String) -> Unit,
    onDisable: () -> Unit = {},
    showRun: Boolean = true
) {
    var editorOpen by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<StPresetDocument?>(null) }
    var exportStatus by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val exportSuccess = stringResource(R.string.st_manager_export_success)
    val exportFailed = stringResource(R.string.st_manager_export_failed)

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val document = pendingExport
        if (uri != null && document != null) {
            scope.launch(Dispatchers.IO) {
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

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        StDirectorPresetCard(
            presets = presets,
            activeId = activeId,
            busy = busy,
            onRun = onRun,
            onManage = { editorOpen = true },
            onDisable = onDisable,
            showRun = showRun
        )
        exportStatus?.let { status ->
            Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
        }
    }

    if (editorOpen) {
        StPresetEditorDialog(
            presets = presets,
            activePresetId = activeId,
            busy = busy,
            error = error,
            onDismiss = { editorOpen = false },
            onSelectPreset = onSelect,
            onSavePreset = onSavePreset,
            onDeletePreset = onDeletePreset,
            onRenamePreset = onRenamePreset,
            onExportPreset = { document ->
                pendingExport = document
                exportLauncher.launch(StPresetExport.suggestedFileName(document))
            },
            onImportPreset = {
                editorOpen = false
                onImport()
            }
        )
    }
}