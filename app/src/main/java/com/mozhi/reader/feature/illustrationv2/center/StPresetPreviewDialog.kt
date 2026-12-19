package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mozhi.reader.R
import com.mozhi.reader.ai.stpreset.StDirectorVariables
import com.mozhi.reader.ai.stpreset.StEntriesRenderResult
import com.mozhi.reader.ai.stpreset.StEntryRenderStatus
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.ai.stpreset.StPresetTemplateEngine
import com.mozhi.reader.ai.stpreset.StRenderedEntry

/**
 * 用一组内置示例上下文渲染整份预设，只展示真正会参与发送的条目；
 * 顶部汇总实际发送条数/字数与跳过统计，条件未命中的条目折叠在默认收起的小节中。
 */
@Composable
fun StPresetPreviewDialog(
    document: StPresetDocument,
    onDismiss: () -> Unit
) {
    var result by remember(document.id, document.entries, document.variableOverrides, document.mergeSystemUser) {
        mutableStateOf<StEntriesRenderResult?>(null)
    }
    var error by remember(document.id, document.entries, document.variableOverrides, document.mergeSystemUser) {
        mutableStateOf<String?>(null)
    }
    var skippedExpanded by remember(document.id, document.entries, document.variableOverrides, document.mergeSystemUser) {
        mutableStateOf(false)
    }

    val previewWorldbook = stringResource(R.string.st_editor_preview_worldbook)
    val vars = StDirectorVariables(
        context = stringResource(R.string.st_editor_preview_context),
        body = stringResource(R.string.st_editor_preview_body),
        userRequest = stringResource(R.string.st_editor_preview_user_request),
        worldbookTrigger = previewWorldbook,
        characters = stringResource(R.string.st_editor_preview_characters),
        genericCharacters = stringResource(R.string.st_editor_preview_generic_characters),
        genericOutfits = stringResource(R.string.st_editor_preview_generic_outfits),
        constantLoreText = previewWorldbook,
        triggeredLoreText = previewWorldbook
    )

    LaunchedEffect(document) {
        runCatching {
            StPresetTemplateEngine.renderEntries(
                doc = document,
                vars = vars,
                initialVariables = document.variableOverrides,
                mergeAdjacent = true,
                mergeSystemUser = document.mergeSystemUser
            )
        }.onSuccess {
            result = it
            error = null
        }.onFailure {
            result = null
            error = it.message ?: it.javaClass.simpleName
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth(0.96f)
                .fillMaxHeight(0.92f)
                .testTag("st-editor-preview-dialog")
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.st_editor_preview_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.st_editor_close)
                        )
                    }
                }
                error?.let {
                    Text(
                        stringResource(R.string.st_editor_preview_error, it),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                result?.let { res ->
                    val sentEntries = res.entries.filter { it.status == StEntryRenderStatus.SENT }
                    val conditionSkipped = res.entries.filter { it.status == StEntryRenderStatus.SKIPPED_CONDITION }
                    val disabledCount = res.entries.count { it.status == StEntryRenderStatus.DISABLED }
                    val sentChars = res.messages.sumOf { it.content.length }
                    val estimatedTokens = (sentChars + 1) / 2
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            stringResource(
                                R.string.v132_st_preview_merged_stats,
                                res.messages.size,
                                sentEntries.size,
                                sentChars,
                                estimatedTokens
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            stringResource(
                                R.string.st_trigger_preview_skip_summary,
                                disabledCount,
                                conditionSkipped.size
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (sentChars > 50_000) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                            modifier = Modifier.fillMaxWidth().testTag("st-preview-heavy-hint")
                        ) {
                            Text(
                                stringResource(R.string.v132_st_preview_heavy_hint),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }
                    // Escaped markers mirror the engine's warning prefixes without Han literals in UI code.
                    val skippedPrefix = "\u5df2\u8df3\u8fc7"
                    val disabledMarker = "\u6761\u5173\u95ed"
                    val conditionMarker = "\u6761\u6761\u4ef6\u672a\u547d\u4e2d"
                    val warnings = res.warnings.filterNot { warning ->
                        warning.startsWith(skippedPrefix) &&
                            (warning.contains(disabledMarker) || warning.contains(conditionMarker))
                    }
                    if (warnings.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    stringResource(R.string.st_editor_preview_warnings),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.error
                                )
                                warnings.forEach {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("·", style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface)
                                        Text(it, style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface)
                                    }
                                }
                            }
                        }
                    }
                    if (sentEntries.isEmpty() && conditionSkipped.isEmpty()) {
                        Text(
                            stringResource(R.string.st_editor_preview_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        LazyColumn(Modifier.weight(1f)) {
                            if (conditionSkipped.isNotEmpty()) {
                                item(key = "condition-skipped-toggle") {
                                    SkippedConditionToggle(
                                        count = conditionSkipped.size,
                                        expanded = skippedExpanded,
                                        onToggle = { skippedExpanded = !skippedExpanded }
                                    )
                                }
                                if (skippedExpanded) {
                                    itemsIndexed(
                                        conditionSkipped,
                                        key = { index, entry ->
                                            "skipped-" + entry.identifier.ifBlank { index.toString() }
                                        }
                                    ) { _, entry -> SkippedConditionRow(entry) }
                                }
                                if (sentEntries.isNotEmpty()) {
                                    item(key = "condition-skipped-divider") {
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.18f)
                                        )
                                    }
                                }
                            }
                            itemsIndexed(
                                sentEntries,
                                key = { index, entry -> "sent-" + entry.identifier.ifBlank { index.toString() } }
                            ) { index, entry ->
                                PreviewEntryRow(entry = entry, index = index)
                                if (index < sentEntries.lastIndex) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.18f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SkippedConditionToggle(count: Int, expanded: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .testTag("st-preview-skipped-toggle")
            .clickable(onClick = onToggle)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(R.string.st_trigger_preview_skipped_condition_section, count),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            stringResource(
                if (expanded) R.string.st_trigger_preview_collapse else R.string.st_trigger_preview_expand
            ),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
private fun SkippedConditionRow(entry: StRenderedEntry) {
    val scheme = MaterialTheme.colorScheme
    val separator = stringResource(R.string.st_trigger_list_separator)
    val words = if (entry.skippedTriggerWords.isNotEmpty()) {
        entry.skippedTriggerWords.joinToString(separator)
    } else {
        stringResource(R.string.st_trigger_preview_skipped_no_words)
    }
    Column(
        modifier = Modifier.fillMaxWidth()
            .testTag("st-preview-skipped-${entry.identifier}")
            .padding(start = 20.dp, top = 2.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            entry.name.ifBlank { entry.identifier },
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            stringResource(R.string.st_trigger_preview_skipped_trigger_words, words),
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PreviewEntryRow(entry: StRenderedEntry, index: Int) {
    val scheme = MaterialTheme.colorScheme
    var expanded by remember(entry.identifier) { mutableStateOf(false) }
    val full = cleanPreview(entry.renderedText, limit = 4000)
    val longText = full.length > 72
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${index + 1}",
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.width(20.dp)
            )
            Text(
                entry.name.ifBlank { entry.identifier },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(6.dp))
            RoleBadge(entry.role)
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(R.string.st_editor_entry_chars, entry.renderedText.length),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant
            )
        }
        if (entry.matchedTriggerWords.isNotEmpty()) {
            val separator = stringResource(R.string.st_trigger_list_separator)
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = scheme.primaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.padding(start = 20.dp)
                    .testTag("st-preview-matched-${entry.identifier}")
            ) {
                Text(
                    stringResource(
                        R.string.st_trigger_preview_matched_label,
                        entry.matchedTriggerWords.joinToString(separator)
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.primary,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                )
            }
        }
        if (full.isNotBlank()) {
            Text(
                full,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = if (expanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 20.dp)
                    .then(if (longText) Modifier.clickable { expanded = !expanded } else Modifier)
            )
            if (longText) {
                TextButton(
                    onClick = { expanded = !expanded },
                    contentPadding = PaddingValues(horizontal = 0.dp),
                    modifier = Modifier.padding(start = 14.dp).height(28.dp)
                ) {
                    Text(
                        stringResource(
                            if (expanded) R.string.st_trigger_preview_collapse
                            else R.string.st_trigger_preview_expand_full
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}