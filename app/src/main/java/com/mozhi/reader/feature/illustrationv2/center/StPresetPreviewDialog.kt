package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
 * 用一组内置示例上下文渲染整份预设，逐条展示渲染结果；渲染失败时在对话框内展示错误文案。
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
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.st_editor_preview_title),
                        style = MaterialTheme.typography.titleLarge,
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
                    Text(
                        stringResource(R.string.st_editor_preview_messages, res.messages.size),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                    if (res.warnings.isNotEmpty()) {
                        Text(
                            stringResource(R.string.st_editor_preview_warnings),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        res.warnings.forEach {
                            Text(it, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error)
                        }
                    }
                    if (res.entries.isEmpty()) {
                        Text(
                            stringResource(R.string.st_editor_preview_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        LazyColumn(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(
                                res.entries,
                                key = { index, entry -> entry.identifier.ifBlank { index.toString() } }
                            ) { index, entry ->
                                PreviewEntryCard(entry = entry, index = index)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewEntryCard(entry: StRenderedEntry, index: Int) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${index + 1}",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant
                )
                RoleBadge(entry.role)
                Column(Modifier.weight(1f)) {
                    Text(
                        entry.name.ifBlank { entry.identifier },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        entry.identifier,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!entry.enabled) {
                    Text(
                        stringResource(R.string.st_editor_preview_disabled),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.error
                    )
                }
            }
            val text = entry.renderedText
            if (text.isBlank()) {
                Text(
                    stringResource(R.string.st_editor_preview_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            } else {
                Text(
                    text,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 20,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    stringResource(R.string.st_editor_preview_chars, entry.renderedText.length),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant
                )
            }
        }
    }
}

