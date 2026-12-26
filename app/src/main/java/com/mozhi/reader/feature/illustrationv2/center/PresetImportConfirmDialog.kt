package com.mozhi.reader.feature.illustrationv2.center

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.imports.StPresetImportKind
import com.mozhi.reader.ai.imports.StPresetImportSuggestion
import com.mozhi.reader.ai.imports.StPresetSourceShape

/** Holds raw imported JSON and auto-detected classification while the user confirms import kind. */
data class PendingPresetImport(
    val rawText: String,
    val fallbackName: String,
    val suggestion: StPresetImportSuggestion
)

/** Extracts a clean preset fallback name from a picked document [Uri], stripping its extension. */
fun Context.readImportDisplayName(uri: Uri, defaultName: String): String = runCatching {
    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0) {
                val raw = cursor.getString(index).orEmpty().trim()
                return@runCatching raw.substringBeforeLast('.').trim()
            }
        }
        ""
    }.orEmpty()
}.getOrDefault("").ifBlank { defaultName }

/**
 * Paper-ink confirmation dialog shown before committing a preset JSON import:
 * displays the auto-detected recommendation and lets the user switch between
 * Single/Excerpt Director and Multi-shot ST Template.
 */
@Composable
fun PresetImportConfirmDialog(
    suggestion: StPresetImportSuggestion,
    busy: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (StPresetImportKind) -> Unit
) {
    var selectedKind by remember(suggestion) { mutableStateOf(suggestion.suggestedKind) }
    val summaryText = when (suggestion.sourceShape) {
        StPresetSourceShape.ENTRIES ->
            stringResource(R.string.v144_import_confirm_summary, suggestion.totalCount, suggestion.enabledCount)
        StPresetSourceShape.PROMPTS ->
            stringResource(R.string.v144_import_confirm_prompt_list, suggestion.totalCount, suggestion.enabledCount)
        StPresetSourceShape.HISTORY ->
            stringResource(R.string.v144_import_confirm_history_turns, suggestion.totalCount)
        StPresetSourceShape.UNKNOWN ->
            stringResource(R.string.v144_import_confirm_no_entries)
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        modifier = Modifier.testTag("preset-import-confirm-dialog"),
        title = {
            Text(
                text = stringResource(R.string.v144_import_confirm_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.v144_import_confirm_name, suggestion.suggestedName),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("preset-import-confirm-name")
                    )
                    Text(
                        text = summaryText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("preset-import-confirm-summary")
                    )
                }
                ImportKindOptionCard(
                    title = stringResource(R.string.v144_import_kind_single_title),
                    description = stringResource(R.string.v144_import_kind_single_desc),
                    selected = selectedKind == StPresetImportKind.LIGHTWEIGHT_DIRECTOR,
                    recommended = suggestion.suggestedKind == StPresetImportKind.LIGHTWEIGHT_DIRECTOR,
                    enabled = !busy,
                    tag = "import-kind-option-single",
                    onClick = { selectedKind = StPresetImportKind.LIGHTWEIGHT_DIRECTOR }
                )
                ImportKindOptionCard(
                    title = stringResource(R.string.v144_import_kind_st_title),
                    description = stringResource(R.string.v144_import_kind_st_desc),
                    selected = selectedKind == StPresetImportKind.MULTI_IMAGE_TEMPLATE,
                    recommended = suggestion.suggestedKind == StPresetImportKind.MULTI_IMAGE_TEMPLATE,
                    enabled = !busy,
                    tag = "import-kind-option-st",
                    onClick = { selectedKind = StPresetImportKind.MULTI_IMAGE_TEMPLATE }
                )
            }
        },
        dismissButton = {
            TextButton(
                enabled = !busy,
                onClick = onDismiss,
                modifier = Modifier.testTag("import-kind-cancel")
            ) {
                Text(stringResource(R.string.common_cancel))
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = { onConfirm(selectedKind) },
                modifier = Modifier.testTag("import-kind-confirm")
            ) {
                Text(
                    text = stringResource(R.string.v144_import_confirm_action),
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    )
}

@Composable
private fun ImportKindOptionCard(
    title: String,
    description: String,
    selected: Boolean,
    recommended: Boolean,
    enabled: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    }
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.42f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RadioButton(
                selected = selected,
                enabled = enabled,
                onClick = onClick,
                modifier = Modifier.size(24.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (recommended) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    ) {
                        Text(
                            text = stringResource(R.string.v144_import_confirm_recommended),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            modifier = Modifier
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .testTag("$tag-recommended")
                        )
                    }
                }
                Text(
                    text = description,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
