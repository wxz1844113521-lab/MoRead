package com.mozhi.reader.feature.bookdetail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.feature.illustrationexport.PortableConfigConflictStrategy
import com.mozhi.reader.feature.illustrationexport.PortableConfigurationErrorCode
import com.mozhi.reader.feature.illustrationexport.PortableConfigurationException
import com.mozhi.reader.feature.illustrationexport.PortableConfigurationPreviewSummary

@Composable
fun PortableConfigImportEntry(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.portable_config_import_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.portable_config_import_entry_summary),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun PortableConfigImportDialog(
    summary: PortableConfigurationPreviewSummary?,
    strategy: PortableConfigConflictStrategy,
    onStrategyChange: (PortableConfigConflictStrategy) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    isBusy: Boolean = false,
    error: Throwable? = null
) {
    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = { Text(stringResource(R.string.portable_config_import_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.portable_config_import_description),
                    style = MaterialTheme.typography.bodyMedium
                )
                if (summary == null) {
                    Text(
                        stringResource(R.string.portable_config_import_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    PortableConfigPreviewSummary(summary)
                }
                if (error != null) {
                    Text(
                        stringResource(R.string.portable_config_import_failed, portableConfigErrorMessage(error)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                PortableConfigStrategyOption(
                    selected = strategy == PortableConfigConflictStrategy.MERGE_KEEP_EXISTING,
                    title = stringResource(R.string.portable_config_strategy_merge),
                    description = stringResource(R.string.portable_config_strategy_merge_desc),
                    enabled = !isBusy,
                    onClick = { onStrategyChange(PortableConfigConflictStrategy.MERGE_KEEP_EXISTING) }
                )
                PortableConfigStrategyOption(
                    selected = strategy == PortableConfigConflictStrategy.OVERWRITE_MATCHING,
                    title = stringResource(R.string.portable_config_strategy_overwrite),
                    description = stringResource(R.string.portable_config_strategy_overwrite_desc),
                    enabled = !isBusy,
                    onClick = { onStrategyChange(PortableConfigConflictStrategy.OVERWRITE_MATCHING) }
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = !isBusy && summary != null && summary.hasChanges
            ) {
                Text(
                    stringResource(
                        if (isBusy) R.string.portable_config_import_busy
                        else R.string.portable_config_import_confirm
                    )
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text(stringResource(R.string.portable_config_import_cancel))
            }
        }
    )
}

@Composable
private fun PortableConfigPreviewSummary(summary: PortableConfigurationPreviewSummary) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(
                R.string.portable_config_import_source,
                summary.sourceTitle,
                summary.schemaVersion
            ),
            style = MaterialTheme.typography.titleSmall
        )
        PreviewLine(stringResource(R.string.portable_config_import_automation, summary.automationMode, summary.automationDensity))
        PreviewLine(stringResource(R.string.portable_config_import_style_tags, summary.visualStyleTagCount))
        PreviewLine(stringResource(R.string.portable_config_import_lore, summary.loreEntryCount))
        PreviewLine(stringResource(R.string.portable_config_import_director, summary.directorPresetCount))
        PreviewLine(stringResource(R.string.portable_config_import_characters, summary.characterCount, summary.lookCount))
        Text(
            stringResource(
                R.string.portable_config_import_changes,
                summary.additionCount,
                summary.conflictCount,
                summary.overwriteCount
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary
        )
        if (!summary.hasChanges) {
            Text(
                stringResource(R.string.portable_config_import_no_changes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PreviewLine(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun PortableConfigStrategyOption(
    selected: Boolean,
    title: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 4.dp)
    ) {
        RadioButton(selected = selected, onClick = onClick, enabled = enabled)
        Column(Modifier.padding(start = 4.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun portableConfigErrorMessage(error: Throwable): String = when (error) {
    is PortableConfigurationException -> when (error.code) {
        PortableConfigurationErrorCode.MALFORMED_JSON -> stringResource(R.string.portable_config_error_malformed)
        PortableConfigurationErrorCode.INVALID_CONTENT -> stringResource(R.string.portable_config_error_invalid_content)
        PortableConfigurationErrorCode.UNSUPPORTED_SCHEMA_VERSION -> stringResource(
            R.string.portable_config_error_unsupported_schema,
            error.schemaVersion ?: -1
        )
    }
    else -> error.message ?: stringResource(R.string.portable_config_error_invalid_content)
}