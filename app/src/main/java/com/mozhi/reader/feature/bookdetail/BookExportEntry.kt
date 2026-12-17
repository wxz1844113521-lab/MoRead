package com.mozhi.reader.feature.bookdetail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R

@Composable
fun BookExportEntry(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.book_export_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.book_export_summary), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun BookExportDialog(
    onDismiss: () -> Unit,
    onEpub: () -> Unit,
    onAlbum: () -> Unit,
    onPortable: () -> Unit,
    onImportPreview: () -> Unit,
    chapterCount: Int = 0,
    range: IntRange? = null,
    onRangeChange: ((IntRange?) -> Unit)? = null,
    onImportConfiguration: (() -> Unit)? = null
) {
    var startText by remember(range) { mutableStateOf(range?.first?.plus(1)?.toString().orEmpty()) }
    var endText by remember(range) { mutableStateOf(range?.last?.plus(1)?.toString().orEmpty()) }
    var rangeError by remember(range) { mutableStateOf<String?>(null) }
    fun emit() {
        if (onRangeChange == null || chapterCount <= 0) return
        val startRaw = startText.trim()
        val endRaw = endText.trim()
        val start = startRaw.toIntOrNull()
        val end = endRaw.toIntOrNull()
        val error = when {
            startRaw.isNotEmpty() && (start == null || start < 1) -> "起始章需为 1–$chapterCount 之间的数字"
            endRaw.isNotEmpty() && (end == null || end < 1) -> "结束章需为 1–$chapterCount 之间的数字"
            start != null && start > chapterCount -> "起始章超出全书范围（共 $chapterCount 章）"
            end != null && end > chapterCount -> "结束章超出全书范围（共 $chapterCount 章）"
            start != null && end != null && start > end -> "起始章不能大于结束章"
            else -> null
        }
        if (error != null) {
            rangeError = error
            return
        }
        rangeError = null
        onRangeChange(when {
            start == null && end == null -> null
            else -> ((start ?: 1) - 1)..((end ?: chapterCount) - 1)
        })
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.book_export_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.book_export_description), style = MaterialTheme.typography.bodyMedium)
                if (chapterCount > 0 && onRangeChange != null) {
                    Text("导出章节范围（留空为全书，共 $chapterCount 章）",
                        style = MaterialTheme.typography.labelMedium)
                    androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(startText, {
                            startText = it.filter(Char::isDigit).take(5); emit()
                        }, singleLine = true, label = { Text("起始章") },
                            placeholder = { Text("留空 = 1") },
                            isError = rangeError != null,
                            modifier = Modifier.weight(1f))
                        OutlinedTextField(endText, {
                            endText = it.filter(Char::isDigit).take(5); emit()
                        }, singleLine = true, label = { Text("结束章") },
                            placeholder = { Text("留空 = $chapterCount") },
                            isError = rangeError != null,
                            modifier = Modifier.weight(1f))
                    }
                    rangeError?.let { Text(it, color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall) }
                        ?: Text(
                            if (range == null) "当前：全书 1–$chapterCount 章"
                            else "当前：第 ${range.first + 1}–${range.last + 1} 章",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = onEpub, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.book_export_epub))
                }
                TextButton(onClick = onAlbum, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.book_export_album))
                }
                TextButton(onClick = onPortable, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.book_export_portable))
                }
                TextButton(onClick = onImportPreview, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.book_export_preview_import))
                }
                if (onImportConfiguration != null) {
                    TextButton(onClick = onImportConfiguration, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.portable_config_import_title))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } }
    )
}
