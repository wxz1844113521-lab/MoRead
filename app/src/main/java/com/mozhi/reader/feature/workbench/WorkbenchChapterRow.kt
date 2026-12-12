package com.mozhi.reader.feature.workbench

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.NovelWorkbenchTaskEntity
import com.mozhi.reader.core.novel.NovelMarksCodec

@Composable
internal fun ChapterWorkbenchRow(
    title: String,
    status: String,
    task: NovelWorkbenchTaskEntity?,
    onDiscard: () -> Unit,
    onRetry: () -> Unit,
    onPreview: () -> Unit,
    onOpen: (() -> Unit)? = null,
    onAdopt: () -> Unit = onOpen ?: {}
) {
    val marks = remember(task?.candidateJson) { task?.takeIf { it.kind == "MARK" }?.let { NovelMarksCodec.decode(it.candidateJson) } }
    WorkbenchSectionCard(modifier = if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(status, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            IconButton(onClick = onPreview) {
                Icon(Icons.Outlined.Visibility, stringResource(R.string.wb_preview_chapter, title))
            }
        }
        if (marks != null) {
            Text(stringResource(R.string.wb_dialogue_count, marks.lines.size), style = MaterialTheme.typography.bodySmall)
            Text(
                stringResource(R.string.wb_people_count, marks.cast.size) + " · " + stringResource(R.string.wb_places_count, marks.places.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val names = marks.cast.take(5).joinToString(" · ") { it.name }
            if (names.isNotBlank()) Text(names, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        } else task?.error?.takeIf(String::isNotBlank)?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        when (task?.status) {
            "REVIEW" -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAdopt, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.wb_review_character_changes)) }
                OutlinedButton(onClick = onDiscard, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.wb_discard)) }
            }
            "FAILED", "UNKNOWN" -> OutlinedButton(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Refresh, null)
                Spacer(Modifier.width(5.dp))
                Text(stringResource(if (task.status == "UNKNOWN") R.string.wb_unknown else R.string.wb_retry))
            }
        }
    }
}

