package com.mozhi.reader.feature.illustrationv2.center

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.illustrationv2.IllustrationAuditLog
import com.mozhi.reader.core.illustrationv2.IllustrationDiagnosticExporter
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 设置页底部的脱敏诊断卡片：展示审计记录数，一键导出脱敏 JSON 诊断包，
 * 并在二次确认后清空本地审计日志。
 */
@Composable
internal fun IllustrationDiagnosticCard(
    auditLog: IllustrationAuditLog? = null,
    cacheDir: File? = null
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val log = remember(auditLog, appContext) {
        auditLog ?: IllustrationAuditLog(IllustrationDiagnosticExporter.sessionAuditLogFile(appContext.filesDir))
    }
    val exporter = remember(log) { IllustrationDiagnosticExporter(log) }
    val scope = rememberCoroutineScope()
    var entryCount by remember(log) { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var exportedPath by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeIsError by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(log) {
        entryCount = withContext(Dispatchers.IO) {
            runCatching { exporter.recentEntryCount() }.getOrDefault(0)
        }
    }

    IllustrationSettingsCard(
        title = stringResource(R.string.resilience_diag_card_title),
        subtitle = stringResource(R.string.resilience_diag_card_subtitle)
    ) {
        Text(
            text = stringResource(R.string.resilience_diag_entry_count, entryCount),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.testTag("resilience-diag-count")
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = {
                    if (busy) return@FilledTonalButton
                    busy = true
                    scope.launch {
                        val targetDir = cacheDir ?: appContext.cacheDir
                        val result = withContext(Dispatchers.IO) {
                            runCatching { exporter.exportToFile(targetDir) }
                        }
                        val file = result.getOrNull()
                        if (file != null) {
                            exportedPath = file.absolutePath
                            entryCount = withContext(Dispatchers.IO) {
                                runCatching { exporter.recentEntryCount() }.getOrDefault(0)
                            }
                            notice = context.getString(R.string.resilience_diag_export_success, file.absolutePath)
                            noticeIsError = false
                        } else {
                            val error = result.exceptionOrNull()
                            val detail = error?.message?.takeIf { it.isNotBlank() }
                                ?: error?.javaClass?.simpleName.orEmpty()
                            notice = context.getString(R.string.resilience_diag_export_failed, detail)
                            noticeIsError = true
                        }
                        busy = false
                    }
                },
                enabled = !busy,
                modifier = Modifier.weight(1f).heightIn(min = 44.dp).testTag("resilience-diag-export")
            ) {
                Text(stringResource(R.string.resilience_diag_export_action))
            }
            OutlinedButton(
                onClick = { showClearConfirm = true },
                enabled = !busy,
                modifier = Modifier.heightIn(min = 44.dp).testTag("resilience-diag-clear")
            ) {
                Text(stringResource(R.string.resilience_diag_clear_action))
            }
        }
        exportedPath?.let { path ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = path,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("resilience-diag-export-path")
                )
                TextButton(
                    onClick = { sharePath(context, path) },
                    modifier = Modifier.testTag("resilience-diag-share")
                ) {
                    Text(stringResource(R.string.resilience_diag_share_action))
                }
            }
        }
        notice?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = if (noticeIsError) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("resilience-diag-notice")
            )
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(stringResource(R.string.resilience_diag_clear_confirm_title)) },
            text = { Text(stringResource(R.string.resilience_diag_clear_confirm_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        if (busy) return@TextButton
                        busy = true
                        scope.launch {
                            val cleared = withContext(Dispatchers.IO) {
                                runCatching { log.clear() }.getOrDefault(false)
                            }
                            if (cleared) {
                                entryCount = withContext(Dispatchers.IO) {
                                    runCatching { exporter.recentEntryCount() }.getOrDefault(0)
                                }
                                exportedPath = null
                                notice = context.getString(R.string.resilience_diag_clear_success)
                                noticeIsError = false
                            } else {
                                notice = context.getString(R.string.resilience_diag_clear_failed)
                                noticeIsError = true
                            }
                            busy = false
                        }
                    },
                    modifier = Modifier.testTag("resilience-diag-clear-confirm")
                ) {
                    Text(stringResource(R.string.resilience_diag_clear_confirm_action))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearConfirm = false },
                    modifier = Modifier.testTag("resilience-diag-clear-cancel")
                ) {
                    Text(stringResource(R.string.resilience_diag_cancel))
                }
            }
        )
    }
}

private fun sharePath(context: Context, path: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, context.getString(R.string.resilience_diag_share_text, path))
    }
    runCatching {
        context.startActivity(
            Intent.createChooser(send, context.getString(R.string.resilience_diag_share_title))
        )
    }
}