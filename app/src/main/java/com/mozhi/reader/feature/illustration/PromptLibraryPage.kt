package com.mozhi.reader.feature.illustration

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.ImagePromptEntity
import com.mozhi.reader.ui.components.MoReadButton
import com.mozhi.reader.ui.components.MoReadButtonStyle
import com.mozhi.reader.ui.components.MoReadPill
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.MoReadSegmented
import com.mozhi.reader.ui.components.MoReadTextField
import com.mozhi.reader.ui.theme.MoReadSpacing
import java.io.File

private val promptFilters = listOf("ALL", "FAVORITE", "HISTORY", "CUSTOM")

@Composable
private fun promptKindLabel(kind: String): String = stringResource(when (kind) {
    "FAVORITE" -> R.string.image_studio_prompt_favorite
    "HISTORY" -> R.string.image_studio_prompt_history
    else -> R.string.image_studio_prompt_custom
})

@Composable
private fun promptFilterLabel(filter: String): String = stringResource(when (filter) {
    "FAVORITE" -> R.string.image_studio_prompt_favorite
    "HISTORY" -> R.string.image_studio_prompt_history
    "CUSTOM" -> R.string.image_studio_prompt_custom
    else -> R.string.image_studio_all
})

/**
 * 提示词库只读写 image_prompts，不碰插图与原文。
 * 搜索在前端完成：一本书的提示词规模有限，避免每次输入都重新订阅数据库。
 */
internal fun LazyListScope.promptPage(state: StudioState, actions: StudioActions) {
    state.promptDraft?.let { draft -> item("prompt-editor") { PromptEditor(draft, state, actions) } }
    item("prompt-new") {
        MoReadButton(stringResource(R.string.image_studio_prompt_new), actions.newPrompt,
            Modifier.fillMaxWidth().testTag("prompt-new"), style = MoReadButtonStyle.Outlined,
            icon = Icons.Outlined.Add, enabled = !state.busy)
    }
    item("prompt-search") {
        MoReadTextField(state.promptQuery, actions.promptQuery, leadingIcon = Icons.Outlined.Search,
            placeholder = stringResource(R.string.image_studio_prompt_search), singleLine = true)
    }
    item("prompt-filter") {
        val filterLabels = promptFilters.map { promptFilterLabel(it) }
        MoReadSegmented(promptFilters, state.promptFilter, actions.promptFilter) { filterLabels[promptFilters.indexOf(it)] }
    }
    val query = state.promptQuery.trim()
    val prompts = state.promptLibrary.filter { prompt ->
        val matchesFilter = state.promptFilter == "ALL" || prompt.kind == state.promptFilter
        val matchesQuery = query.isBlank() || prompt.title.contains(query, ignoreCase = true) ||
            prompt.positive.contains(query, ignoreCase = true) || prompt.negative.contains(query, ignoreCase = true)
        matchesFilter && matchesQuery
    }
    if (prompts.isEmpty()) {
        item("prompt-empty") { MoReadSection {
            Text(stringResource(if (state.promptLibrary.isEmpty()) R.string.image_studio_prompt_empty
                else R.string.image_studio_prompt_no_match),
                Modifier.padding(MoReadSpacing.l), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } }
        return
    }
    items(prompts, key = { "prompt-${it.id}" }) { prompt ->
        PromptCard(prompt, state, actions, Modifier.testTag("prompt-card-${prompt.id}"))
    }
}

@Composable
private fun PromptCard(prompt: ImagePromptEntity, state: StudioState, actions: StudioActions, modifier: Modifier = Modifier) {
    var deleting by remember { mutableStateOf(false) }
    MoReadSection(modifier) {
        Column(Modifier.padding(horizontal = MoReadSpacing.l, vertical = MoReadSpacing.m),
            verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
            if (prompt.title.isNotBlank()) {
                Text(prompt.title, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
            val linked = prompt.imagePath.takeIf { it.isNotBlank() }
            if (linked != null) Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                AsyncImage(File(linked), null, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)))
                Text(stringResource(R.string.image_studio_prompt_image_linked),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(prompt.positive, style = MaterialTheme.typography.bodyMedium, maxLines = 4,
                overflow = TextOverflow.Ellipsis)
            if (prompt.negative.isNotBlank()) {
                Text(stringResource(R.string.image_studio_prompt_negative, prompt.negative),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                MoReadPill(promptKindLabel(prompt.kind))
                Text(stringResource(R.string.image_studio_prompt_used, prompt.useCount),
                    Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { actions.usePrompt(prompt) }) {
                    Text(stringResource(R.string.image_studio_prompt_use))
                }
                TextButton(onClick = { actions.editPrompt(prompt) },
                    modifier = Modifier.testTag("prompt-edit-${prompt.id}")) {
                    Text(stringResource(R.string.image_studio_prompt_edit))
                }
                TextButton(onClick = { deleting = true }) {
                    Text(stringResource(R.string.image_studio_delete),
                        color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    if (deleting) AlertDialog(onDismissRequest = { deleting = false },
        title = { Text(stringResource(R.string.image_studio_prompt_delete_title)) },
        text = { Text(stringResource(R.string.image_studio_prompt_delete_hint)) },
        confirmButton = { TextButton(onClick = { deleting = false; actions.deletePrompt(prompt) }) {
            Text(stringResource(R.string.image_studio_delete), color = MaterialTheme.colorScheme.error)
        } },
        dismissButton = { TextButton(onClick = { deleting = false }) {
            Text(stringResource(R.string.image_studio_cancel))
        } })
}

/**
 * 提示词编辑：只改 image_prompts 这一条记录，不改正文、不触发生图。
 * 关联图片从本书已有作品里选，让一条提示词能直接说明「它对应哪张图」。
 * 编辑区内嵌在提示词页顶部，避免在整页 Dialog 上再叠一层 Dialog 窗口。
 */
@Composable
internal fun PromptEditor(draft: ImagePromptEntity, state: StudioState, actions: StudioActions) {
    var picking by remember { mutableStateOf(false) }
    MoReadSection(Modifier.testTag("prompt-editor")) {
        Column(Modifier.padding(horizontal = MoReadSpacing.l, vertical = MoReadSpacing.m),
            verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.image_studio_prompt_edit), Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = actions.closePromptEditor) {
                    Text(stringResource(R.string.image_studio_prompt_discard))
                }
            }
            MoReadTextField(draft.title, { actions.promptDraft(draft.copy(title = it.take(80))) },
                label = stringResource(R.string.image_studio_prompt_title), singleLine = true)
            MoReadTextField(draft.positive, { actions.promptDraft(draft.copy(positive = it)) },
                label = stringResource(R.string.image_studio_prompt_positive_label),
                singleLine = false, minLines = 3)
            MoReadTextField(draft.negative, { actions.promptDraft(draft.copy(negative = it)) },
                label = stringResource(R.string.image_studio_prompt_negative_label),
                singleLine = false, minLines = 2)
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                MoReadButton(stringResource(R.string.image_studio_prompt_link_image), { picking = !picking },
                    style = MoReadButtonStyle.Outlined, icon = Icons.Outlined.Image)
                Text(if (draft.imagePath.isBlank()) stringResource(R.string.image_studio_prompt_no_image)
                    else stringResource(R.string.image_studio_prompt_image_linked),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (picking) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                    items(state.gallery, key = { "prompt-image-${it.id}" }) { image ->
                        Column(Modifier.width(88.dp)) {
                            AsyncImage(File(image.imagePath), null, contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().aspectRatio(4f / 3f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .testTag("prompt-image-${image.id}"))
                            TextButton(onClick = {
                                actions.promptDraft(draft.copy(imagePath = image.imagePath))
                                picking = false
                            }, modifier = Modifier.height(32.dp)) {
                                Text(stringResource(R.string.image_studio_prompt_use),
                                    style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
            MoReadButton(stringResource(R.string.image_studio_prompt_save), actions.savePromptDraft,
                Modifier.fillMaxWidth().testTag("prompt-save"),
                enabled = draft.positive.isNotBlank() && !state.busy)
        }
    }
}
