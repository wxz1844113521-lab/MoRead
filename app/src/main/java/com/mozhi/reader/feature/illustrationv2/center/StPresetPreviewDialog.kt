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
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.ai.stpreset.StPresetTemplateEngine
import com.mozhi.reader.ai.stpreset.StRenderedEntry

/**
 * 用一组内置示例上下文渲染整份预设，只展示真正会参与发送的条目；关闭的条目合并成一行计数提示。
 */
@Composable
fun StPresetPreviewDialog(
    document: StPresetDocument,
    onDismiss: () -> Unit
) {
    var result by remember(document.id, document.entries, document.variableOverrides) {
        mutableStateOf<StEntriesRenderResult?>(null)
    }
    var error by remember(document.id, document.entries, document.variableOverrides) {
        mutableStateOf<String?>(null)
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
                initialVariables = document.variableOverrides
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
                    val active = res.entries.filter { it.enabled }
                    val skipped = res.entries.size - active.size
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.st_editor_preview_messages, res.messages.size),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (skipped > 0) {
                            Text(
                                "  ·  已跳过 $skipped 条关闭条目",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    val warnings = res.warnings.filterNot { it.startsWith("已跳过") && it.contains("条关闭") }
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
                    val shown = active.filter { it.renderedText.isNotBlank() }
                    if (shown.isEmpty()) {
                        Text(
                            stringResource(R.string.st_editor_preview_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        LazyColumn(Modifier.weight(1f)) {
                            itemsIndexed(
                                shown,
                                key = { index, entry -> entry.identifier.ifBlank { index.toString() } }
                            ) { index, entry ->
                                PreviewEntryRow(entry = entry, index = index)
                                if (index < shown.lastIndex) {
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
                "${entry.renderedText.length} 字",
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant
            )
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
                    Text(if (expanded) "收起" else "展开全文",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}