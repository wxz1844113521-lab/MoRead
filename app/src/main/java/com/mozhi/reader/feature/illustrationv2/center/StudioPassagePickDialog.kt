package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ui.components.MoReadBottomSheet
import java.util.UUID

/**
 * In-place chapter passage picker opened from Studio's toolbar "选段" button, allowing users to
 * pick one or more paragraphs directly inside the storyboard view and generate shots immediately.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StudioPassagePickSheet(
    chapterIndex: Int,
    chapterBody: String,
    onDismiss: () -> Unit,
    onConfirm: (List<SelectedPassage>) -> Unit
) {
    val paragraphs = remember(chapterIndex, chapterBody) {
        extractChapterParagraphs(chapterIndex, chapterBody)
    }
    val selectedIds = remember(chapterIndex, chapterBody) { mutableStateListOf<String>() }

    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
                .testTag("studio-passage-pick-sheet"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.v139_studio_tool_select),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.i18n_cleanup_close))
                }
            }
            if (paragraphs.isEmpty()) {
                Text(
                    text = stringResource(R.string.v139_studio_feed_empty_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(paragraphs, key = { _, item -> item.id }) { idx, passage ->
                        val picked = passage.id in selectedIds
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (picked) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                            else MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(
                                1.dp,
                                if (picked) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    if (picked) selectedIds.remove(passage.id) else selectedIds.add(passage.id)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    if (picked) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = if (picked) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${idx + 1}. ${passage.text}",
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
                Button(
                    onClick = {
                        val chosen = paragraphs.filter { it.id in selectedIds }
                        if (chosen.isNotEmpty()) onConfirm(chosen)
                    },
                    enabled = selectedIds.isNotEmpty(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp)
                ) {
                    Text(
                        stringResource(R.string.v139_studio_btn_generate) +
                            if (selectedIds.isNotEmpty()) " (${selectedIds.size})" else ""
                    )
                }
            }
        }
    }
}

private fun extractChapterParagraphs(chapterIndex: Int, body: String): List<SelectedPassage> {
    if (body.isBlank()) return emptyList()
    val result = ArrayList<SelectedPassage>()
    var offset = 0
    for (line in body.split('\n')) {
        val len = line.length
        val trimmed = line.trim()
        if (trimmed.length >= 6) {
            val leadSpaces = line.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
            val start = offset + leadSpaces
            val end = (offset + len - (line.length - line.trimEnd().length)).coerceAtLeast(start + 1)
            result += SelectedPassage(
                id = "pick-${UUID.randomUUID()}",
                chapterIndex = chapterIndex,
                startOffset = start,
                endOffset = end,
                text = body.substring(start, end)
            )
        }
        offset += len + 1
    }
    return result
}
