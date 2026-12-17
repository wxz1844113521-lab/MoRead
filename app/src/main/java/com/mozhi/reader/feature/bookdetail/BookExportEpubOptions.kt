package com.mozhi.reader.feature.bookdetail

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.feature.illustrationexport.EpubExportOptions
import com.mozhi.reader.feature.illustrationexport.EpubExportSizeEstimate
import com.mozhi.reader.feature.illustrationexport.EpubImageFormat
import com.mozhi.reader.feature.illustrationexport.EpubJpegQuality

/** Format, JPEG quality, title-page toggle and live size estimate controls for EPUB export. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EpubExportOptionsSection(
    options: EpubExportOptions,
    onOptionsChange: (EpubExportOptions) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.book_export_format_title), style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            EpubImageFormat.entries.forEach { format ->
                FilterChip(
                    selected = options.imageFormat == format,
                    onClick = { onOptionsChange(options.copy(imageFormat = format)) },
                    label = { Text(stringResource(format.labelRes())) }
                )
            }
        }
        Text(
            stringResource(options.imageFormat.descriptionRes()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (options.imageFormat == EpubImageFormat.JPEG) {
            Text(stringResource(R.string.book_export_quality_title), style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                EpubJpegQuality.entries.forEach { tier ->
                    FilterChip(
                        selected = options.jpegQuality == tier,
                        onClick = { onOptionsChange(options.copy(jpegQuality = tier)) },
                        label = { Text(stringResource(tier.labelRes())) }
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.book_export_title_page_toggle), style = MaterialTheme.typography.bodyMedium)
                Text(
                    stringResource(R.string.book_export_title_page_toggle_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = options.includeCoverAndTitlePage,
                onCheckedChange = { checked ->
                    onOptionsChange(options.copy(includeCoverAndTitlePage = checked))
                }
            )
        }
    }
}

/** Live size estimate bar shown before starting an EPUB export. */
@Composable
internal fun EpubExportEstimateBar(
    estimate: EpubExportSizeEstimate?,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHighest
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(stringResource(R.string.book_export_estimate_title), style = MaterialTheme.typography.labelMedium)
            Text(
                if (estimate == null) {
                    stringResource(R.string.book_export_estimate_unavailable)
                } else {
                    stringResource(
                        R.string.book_export_estimate_summary,
                        estimate.formattedSize,
                        estimate.illustrationCount
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (estimate == null) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.primary
                }
            )
            LinearProgressIndicator(
                progress = { estimate?.sizeFraction ?: 0f },
                modifier = Modifier.fillMaxWidth().height(4.dp),
                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                drawStopIndicator = {}
            )
        }
    }
}

@StringRes
private fun EpubImageFormat.labelRes(): Int = when (this) {
    EpubImageFormat.ORIGINAL -> R.string.book_export_format_original
    EpubImageFormat.JPEG -> R.string.book_export_format_jpeg
    EpubImageFormat.PNG -> R.string.book_export_format_png
}

@StringRes
private fun EpubImageFormat.descriptionRes(): Int = when (this) {
    EpubImageFormat.ORIGINAL -> R.string.book_export_format_original_desc
    EpubImageFormat.JPEG -> R.string.book_export_format_jpeg_desc
    EpubImageFormat.PNG -> R.string.book_export_format_png_desc
}

@StringRes
private fun EpubJpegQuality.labelRes(): Int = when (this) {
    EpubJpegQuality.HIGH -> R.string.book_export_quality_high
    EpubJpegQuality.BALANCED -> R.string.book_export_quality_balanced
    EpubJpegQuality.COMPACT -> R.string.book_export_quality_compact
}