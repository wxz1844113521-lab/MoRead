package com.mozhi.reader.feature.bookdetail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.feature.illustrationexport.EpubExportEstimateSource
import com.mozhi.reader.feature.illustrationexport.EpubExportOptions
import com.mozhi.reader.feature.illustrationexport.EpubExportSizeEstimator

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
    onImportConfiguration: (() -> Unit)? = null,
    epubOptions: EpubExportOptions = EpubExportOptions(),
    onEpubOptionsChange: ((EpubExportOptions) -> Unit)? = null,
    epubEstimateSource: EpubExportEstimateSource? = null,
    onEpubWithOptions: ((EpubExportOptions) -> Unit)? = null
) {
    val context = LocalContext.current
    var startText by remember(range) { mutableStateOf(range?.first?.plus(1)?.toString().orEmpty()) }
    var endText by remember(range) { mutableStateOf(range?.last?.plus(1)?.toString().orEmpty()) }
    var rangeError by remember(range) { mutableStateOf<String?>(null) }
    var options by remember(epubOptions) { mutableStateOf(epubOptions) }
    fun updateOptions(updated: EpubExportOptions) {
        options = updated
        onEpubOptionsChange?.invoke(updated)
    }
    fun emit() {
        if (onRangeChange == null || chapterCount <= 0) return
        val startRaw = startText.trim()
        val endRaw = endText.trim()
        val start = startRaw.toIntOrNull()
        val end = endRaw.toIntOrNull()
        val error = when {
            startRaw.isNotEmpty() && (start == null || start < 1) ->
                context.getString(R.string.book_export_range_error_start_invalid, chapterCount)
            endRaw.isNotEmpty() && (end == null || end < 1) ->
                context.getString(R.string.book_export_range_error_end_invalid, chapterCount)
            start != null && start > chapterCount ->
                context.getString(R.string.book_export_range_error_start_out_of_range, chapterCount)
            end != null && end > chapterCount ->
                context.getString(R.string.book_export_range_error_end_out_of_range, chapterCount)
            start != null && end != null && start > end ->
                context.getString(R.string.book_export_range_error_start_after_end)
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
    val estimate = remember(epubEstimateSource, range, options) {
        epubEstimateSource?.let { EpubExportSizeEstimator.estimate(it, range, options) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.book_export_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(stringResource(R.string.book_export_description), style = MaterialTheme.typography.bodyMedium)
                if (chapterCount > 0 && onRangeChange != null) {
                    Text(
                        stringResource(R.string.book_export_range_label, chapterCount),
                        style = MaterialTheme.typography.labelMedium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(startText, {
                            startText = it.filter(Char::isDigit).take(5); emit()
                        }, singleLine = true, label = { Text(stringResource(R.string.book_export_range_start)) },
                            placeholder = { Text(stringResource(R.string.book_export_range_start_hint)) },
                            isError = rangeError != null,
                            modifier = Modifier.weight(1f))
                        OutlinedTextField(endText, {
                            endText = it.filter(Char::isDigit).take(5); emit()
                        }, singleLine = true, label = { Text(stringResource(R.string.book_export_range_end)) },
                            placeholder = { Text(stringResource(R.string.book_export_range_end_hint, chapterCount)) },
                            isError = rangeError != null,
                            modifier = Modifier.weight(1f))
                    }
                    rangeError?.let { Text(it, color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall) }
                        ?: Text(
                            if (range == null) stringResource(R.string.book_export_range_current_all, chapterCount)
                            else stringResource(R.string.book_export_range_current, range.first + 1, range.last + 1),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                EpubExportOptionsSection(
                    options = options,
                    onOptionsChange = { updated -> updateOptions(updated) }
                )
                EpubExportEstimateBar(estimate)
                TextButton(
                    onClick = {
                        val withOptions = onEpubWithOptions
                        if (withOptions != null) withOptions(options) else onEpub()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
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