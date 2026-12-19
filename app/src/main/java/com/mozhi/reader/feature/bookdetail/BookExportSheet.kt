package com.mozhi.reader.feature.bookdetail

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.feature.illustrationexport.EpubExportEstimateSource
import com.mozhi.reader.feature.illustrationexport.EpubExportOptions
import com.mozhi.reader.feature.illustrationexport.EpubExportSizeEstimator
import com.mozhi.reader.ui.components.MoReadBottomSheet

/** Holds the export sheet state, system document launchers and live estimate wiring. */
@Composable
internal fun BookExportHost(
    show: Boolean,
    bookTitle: String,
    chapterCount: Int,
    viewModel: BookDetailViewModel,
    onDismiss: () -> Unit
) {
    var range by remember { mutableStateOf<IntRange?>(null) }
    var options by remember { mutableStateOf(EpubExportOptions()) }
    var pendingRange by remember { mutableStateOf<IntRange?>(null) }
    var pendingOptions by remember { mutableStateOf(EpubExportOptions()) }
    val safeTitle = bookTitle.safeExportName()
    // Launchers stay composed while the sheet is hidden so the returned Uri is never missed.
    val epubExport = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/epub+zip")
    ) { uri -> uri?.let { viewModel.exportIllustratedEpub(it, pendingRange, pendingOptions) } }
    val albumExport = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri -> uri?.let(viewModel::exportIllustrationAlbum) }
    val portableExport = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri -> uri?.let(viewModel::exportPortableBook) }
    val portableImport = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let(viewModel::previewPortableBook) }
    if (!show) return
    val estimateSource by viewModel.epubEstimateSource.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.prepareEpubEstimate() }
    BookExportDialog(
        onDismiss = onDismiss,
        onEpub = { onDismiss(); epubExport.launch("$safeTitle.epub") },
        onAlbum = { onDismiss(); albumExport.launch("$safeTitle-illustration-album.zip") },
        onPortable = { onDismiss(); portableExport.launch("$safeTitle-portable-book.zip") },
        onImportPreview = {
            onDismiss()
            portableImport.launch(arrayOf("application/zip", "application/octet-stream"))
        },
        chapterCount = chapterCount,
        range = range,
        onRangeChange = { range = it },
        epubOptions = options,
        onEpubOptionsChange = { options = it },
        epubEstimateSource = estimateSource,
        onEpubWithOptions = { selected ->
            pendingOptions = selected
            pendingRange = range
            onDismiss()
            epubExport.launch("$safeTitle.epub")
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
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
    MoReadBottomSheet(onDismissRequest = onDismiss) {
        BookExportSheetContent(
            onEpub = onEpub,
            onAlbum = onAlbum,
            onPortable = onPortable,
            onImportPreview = onImportPreview,
            chapterCount = chapterCount,
            range = range,
            onRangeChange = onRangeChange,
            onImportConfiguration = onImportConfiguration,
            epubOptions = epubOptions,
            onEpubOptionsChange = onEpubOptionsChange,
            epubEstimateSource = epubEstimateSource,
            onEpubWithOptions = onEpubWithOptions
        )
    }
}

@Composable
internal fun BookExportSheetContent(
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
    Column(
        modifier = Modifier.fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp)
            .padding(bottom = 24.dp)
            .testTag("book-export-sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            stringResource(R.string.book_export_title),
            style = MaterialTheme.typography.headlineSmall,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            stringResource(R.string.v133_book_export_description_short),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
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
            rangeError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            } ?: Text(
                if (range == null) stringResource(R.string.book_export_range_current_all, chapterCount)
                else stringResource(R.string.book_export_range_current, range.first + 1, range.last + 1),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        EpubExportOptionsSection(
            options = options,
            onOptionsChange = { updated -> updateOptions(updated) }
        )
        EpubExportEstimateBar(estimate)
        Button(
            onClick = {
                val withOptions = onEpubWithOptions
                if (withOptions != null) withOptions(options) else onEpub()
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("book-export-epub-primary")
        ) {
            Text(stringResource(R.string.book_export_epub))
        }
        Column(Modifier.fillMaxWidth()) {
            BookExportSecondaryItem(
                title = stringResource(R.string.book_export_album),
                description = stringResource(R.string.v133_book_export_album_desc),
                onClick = onAlbum,
                testTag = "book-export-album"
            )
            BookExportSecondaryItem(
                title = stringResource(R.string.book_export_portable),
                description = stringResource(R.string.v133_book_export_portable_desc),
                onClick = onPortable,
                testTag = "book-export-portable"
            )
            BookExportSecondaryItem(
                title = stringResource(R.string.book_export_preview_import),
                description = stringResource(R.string.v133_book_export_preview_desc),
                onClick = onImportPreview,
                testTag = "book-export-preview"
            )
            if (onImportConfiguration != null) {
                BookExportSecondaryItem(
                    title = stringResource(R.string.portable_config_import_title),
                    description = stringResource(R.string.portable_config_import_entry_summary),
                    onClick = onImportConfiguration,
                    testTag = "book-export-import-config"
                )
            }
        }
    }
}

@Composable
private fun BookExportSecondaryItem(
    title: String,
    description: String,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
            .padding(vertical = 10.dp).testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            Icons.Outlined.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}