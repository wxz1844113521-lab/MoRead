package com.mozhi.reader.feature.illustrationv2.center

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.ai.stpreset.StPresetExport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 卡片本体：导入 / 运行 / 管理入口，当前生效预设与启用条目计数，可点击切换的预设 chip。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StDirectorPresetCard(
    presets: List<StPresetDocument>,
    activeId: String?,
    busy: Boolean,
    onImport: () -> Unit,
    onSelect: (String) -> Unit,
    onRun: () -> Unit,
    onManage: () -> Unit
) {
    val active = presets.firstOrNull { it.id == activeId }
    Surface(shape = RoundedCornerShape(14.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.st_director_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.st_director_intro), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onImport, enabled = !busy, modifier = Modifier.weight(1f).testTag("st-director-import")) {
                    Text(stringResource(R.string.st_director_import), maxLines = 1)
                }
                OutlinedButton(onClick = onRun, enabled = !busy && active != null,
                    modifier = Modifier.weight(1f).testTag("st-director-run")) {
                    Text(stringResource(R.string.st_director_run), maxLines = 1)
                }
            }
            OutlinedButton(onClick = onManage, enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("st-director-manage")) {
                Text(stringResource(R.string.st_manager_manage), maxLines = 1)
            }
            Text(
                if (active == null) stringResource(R.string.st_director_none)
                else stringResource(R.string.st_director_active, active.name),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary
            )
            active?.let { document ->
                Text(stringResource(R.string.st_director_entries, document.enabledEntries.size, document.entries.size),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (presets.isEmpty()) {
                Text(stringResource(R.string.st_manager_empty), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            presets.forEach { document ->
                FilterChip(
                    selected = document.id == activeId,
                    enabled = !busy,
                    onClick = { onSelect(document.id) },
                    label = { Text(document.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.fillMaxWidth().testTag("st-director-preset-${document.id}")
                )
            }
        }
    }
}

/**
 * 对外暴露的预设管理区块：包装原卡片，接入编辑器对话框与 JSON 导出。
 * 导入仍走外部传入的 [onImport]（由上层启动文件选择器）。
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
    onRenamePreset: (String, String) -> Unit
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

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        StDirectorPresetCard(
            presets = presets,
            activeId = activeId,
            busy = busy,
            onImport = onImport,
            onSelect = onSelect,
            onRun = onRun,
            onManage = { editorOpen = true }
        )
        exportStatus?.let { status ->
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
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
