package com.mozhi.reader.feature.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.ai.novel.NovelMarkDirector
import com.mozhi.reader.ai.novel.NovelStageArtItem
import com.mozhi.reader.ai.novel.NovelStageArtState
import com.mozhi.reader.ai.novel.NovelStageRepository
import com.mozhi.reader.ai.novel.NovelStageStatus
import com.mozhi.reader.core.media.SpriteCutoutCache
import java.io.File

/** Removes legacy alarming relay cost warning fragments from display summaries. */
internal fun sanitizeBillingSummaryForDisplay(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val cleaned = raw.split("·")
        .map(String::trim)
        .filter { part ->
            part.isNotBlank() &&
                !part.contains("实际费用未知") &&
                !part.contains("不能保证不扣费")
        }
        .joinToString(" · ")
    return cleaned.takeIf(String::isNotBlank)
}

/**
 * Compact chapter art summary board shared by VN and Reader settings.
 * Defaults to a slim summary row with quick retry/fill actions; full item list expands on demand.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NovelStageArtBoard(
    status: NovelStageStatus?,
    marking: Boolean,
    markingWorking: Boolean,
    artWorking: Boolean,
    markingModel: String? = null,
    imageModel: String? = null,
    billingSummary: String? = null,
    onRefreshArt: () -> Unit,
    onRetrySingleArt: (kind: String, name: String, promptOverride: String?, sizeOverride: String?) -> Unit,
    onRetryFailedArt: () -> Unit,
    onCancelArt: () -> Unit,
    onRetryMark: () -> Unit,
    onOpenBatchDialog: () -> Unit,
    onBatchStop: () -> Unit,
    onOpenImageStudio: (() -> Unit)? = null,
    onOpenAiServices: () -> Unit,
    onOpenImageGenSettings: () -> Unit,
    onPreviewImage: ((String) -> Unit)? = null,
    initiallyExpanded: Boolean = false
) {
    var detailsExpanded by remember { mutableStateOf(initiallyExpanded) }
    var editingItem by remember { mutableStateOf<NovelStageArtItem?>(null) }
    var internalPreviewPath by remember { mutableStateOf<String?>(null) }
    val showImage: (String) -> Unit = onPreviewImage ?: { path -> internalPreviewPath = path }

    val totalCount = status?.totalArtItemsCount ?: 0
    val doneCount = status?.completedArtItemsCount ?: 0
    val failedItems = status?.failedArtItems.orEmpty()
    val isDrawingNow = artWorking || status?.generatingArtItem != null
    val progressFraction = if (totalCount > 0) (doneCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f) else 0f
    val cleanBilling = remember(billingSummary) { sanitizeBillingSummaryForDisplay(billingSummary) }

    val summaryTitle = when {
        status != null && status.done && totalCount > 0 && failedItems.isNotEmpty() ->
            stringResource(R.string.vn_art_board_summary_failed, doneCount, totalCount, failedItems.size)
        status != null && status.done && totalCount > 0 ->
            stringResource(R.string.vn_art_board_summary_done, doneCount, totalCount)
        else -> stringResource(R.string.vn_art_board_summary_idle)
    }

    val stateSubtitle = when {
        !marking -> stringResource(R.string.vn_art_board_state_mark_off)
        status == null -> stringResource(R.string.vn_art_board_state_loading)
        markingWorking -> stringResource(R.string.vn_art_board_state_marking)
        isDrawingNow -> {
            val activeLabel = status?.activeTaskLabel ?: status?.generatingArtItem?.let {
                "${kindLabel(it.kind)}「${it.name}」"
            } ?: stringResource(R.string.vn_art_board_state_queued)
            stringResource(R.string.vn_art_board_state_drawing, activeLabel)
        }
        status.working -> stringResource(R.string.vn_art_board_state_working)
        status.status == NovelMarkDirector.STATUS_DONE && !status.isCurrentRevision ->
            stringResource(R.string.vn_art_board_state_rev_stale)
        status.status == NovelMarkDirector.STATUS_DONE && status.error != null ->
            stringResource(R.string.vn_art_board_state_done_prev_err, status.error)
        status.status == NovelMarkDirector.STATUS_DONE -> stringResource(R.string.vn_art_board_state_done)
        status.status == NovelMarkDirector.STATUS_FAILED ->
            stringResource(R.string.vn_art_board_state_failed, status.error ?: stringResource(R.string.vn_art_board_state_unknown_err))
        status.status == "STALE" -> stringResource(R.string.vn_art_board_state_stale)
        else -> stringResource(R.string.vn_art_board_state_waiting)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vn-art-board")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { detailsExpanded = !detailsExpanded }
                    .padding(vertical = 2.dp)
                    .testTag("vn-art-board-header"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = summaryTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (failedItems.isNotEmpty() || status?.status == NovelMarkDirector.STATUS_FAILED) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stateSubtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = if (detailsExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = stringResource(
                        if (detailsExpanded) R.string.vn_art_board_collapse else R.string.vn_art_board_expand
                    ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }

            if (status != null && status.done && totalCount > 0) {
                LinearProgressIndicator(progress = { progressFraction }, modifier = Modifier.fillMaxWidth())
            } else if (markingWorking || isDrawingNow || status?.working == true) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            val batch = status?.batchState
            if (batch != null && (batch.active || batch.completed > 0)) {
                val prefix = stringResource(
                    if (batch.active) R.string.vn_art_board_batch_active else R.string.vn_art_board_batch_last
                )
                val failedSuffix = if (batch.failed > 0) {
                    stringResource(R.string.vn_art_board_batch_failed_suffix, batch.failed)
                } else ""
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(
                            R.string.vn_art_board_batch_line,
                            prefix,
                            batch.startChapterIndex + 1,
                            batch.endChapterIndex + 1,
                            batch.completed,
                            batch.total,
                            failedSuffix
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (batch.failed > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (batch.active) {
                        TextButton(onClick = onBatchStop, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                            Text(stringResource(R.string.vn_art_board_batch_stop))
                        }
                    }
                }
                if (!batch.lastError.isNullOrBlank()) {
                    Text(
                        stringResource(R.string.vn_art_board_batch_last_error, batch.lastError),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (failedItems.isNotEmpty()) {
                    FilledTonalButton(
                        onClick = onRetryFailedArt,
                        enabled = status?.done == true && !markingWorking && !isDrawingNow,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text(stringResource(R.string.vn_art_board_retry_failed), style = MaterialTheme.typography.labelMedium)
                    }
                }
                FilledTonalButton(
                    onClick = onRefreshArt,
                    enabled = status?.done == true && !markingWorking && !isDrawingNow,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(
                        stringResource(if (isDrawingNow) R.string.vn_art_board_generating else R.string.vn_art_board_fill_missing),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                if (isDrawingNow) {
                    TextButton(onClick = onCancelArt, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                        Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(2.dp))
                        Text(stringResource(R.string.vn_art_board_stop), color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = { detailsExpanded = !detailsExpanded },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            stringResource(if (detailsExpanded) R.string.vn_art_board_collapse else R.string.vn_art_board_expand),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }

            AnimatedVisibility(visible = detailsExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    if (!cleanBilling.isNullOrBlank() || !imageModel.isNullOrBlank() || !markingModel.isNullOrBlank()) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (!markingModel.isNullOrBlank()) {
                                Text(
                                    stringResource(R.string.vn_art_board_marking_model, markingModel),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (!imageModel.isNullOrBlank()) {
                                Text(
                                    stringResource(R.string.vn_art_board_image_model, imageModel),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (!cleanBilling.isNullOrBlank()) {
                                val isAnlasWarning = cleanBilling.contains("anlas", ignoreCase = true)
                                Text(
                                    stringResource(R.string.vn_art_board_policy, cleanBilling),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isAnlasWarning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    if (status != null && status.done) {
                        val cgGroup = stringResource(R.string.vn_art_board_group_cg) to
                            listOf(status.cgStatus).filter { it.state != NovelStageArtState.NOT_NEEDED }
                        val bgGroup = stringResource(R.string.vn_art_board_group_bg) to status.backgrounds
                        val spGroup = stringResource(R.string.vn_art_board_group_sprite) to status.sprites
                        listOf(cgGroup, bgGroup, spGroup)
                            .filter { it.second.isNotEmpty() }
                            .forEach { (groupTitle, items) ->
                                Text(
                                    text = "$groupTitle（${items.count { it.state == NovelStageArtState.GENERATED }}/${items.size}）",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                items.forEach { item ->
                                    NovelArtItemCard(
                                        item = item,
                                        busy = isDrawingNow || markingWorking,
                                        onRetryDirect = { onRetrySingleArt(item.kind, item.name, null, null) },
                                        onEditAndRetry = { editingItem = item },
                                        onPreview = showImage
                                    )
                                }
                            }
                    }

                    FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = onRetryMark,
                            enabled = !markingWorking && !isDrawingNow,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) { Text(stringResource(R.string.vn_art_board_remark), style = MaterialTheme.typography.labelSmall) }
                        if (batch?.active != true) {
                            TextButton(onClick = onOpenBatchDialog, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                                Text(stringResource(R.string.vn_art_board_batch), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        if (onOpenImageStudio != null) {
                            TextButton(
                                onClick = onOpenImageStudio,
                                enabled = status?.done == true,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) { Text(stringResource(R.string.vn_art_board_studio), style = MaterialTheme.typography.labelSmall) }
                        }
                        TextButton(onClick = onOpenAiServices, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                            Text(stringResource(R.string.vn_art_board_text_model), style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(onClick = onOpenImageGenSettings, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                            Text(stringResource(R.string.vn_art_board_image_api), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }

    editingItem?.let { target ->
        NovelSingleArtRemedyDialog(
            item = target,
            onDismiss = { editingItem = null },
            onConfirm = { promptText, sizeChoice ->
                editingItem = null
                onRetrySingleArt(target.kind, target.name, promptText, sizeChoice)
            }
        )
    }

    internalPreviewPath?.let { path ->
        Dialog(onDismissRequest = { internalPreviewPath = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(
                modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.92f)).clickable { internalPreviewPath = null },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = File(path),
                    contentDescription = stringResource(R.string.vn_art_board_preview_desc),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(16.dp)
                )
            }
        }
    }
}

@Composable
private fun NovelArtItemCard(
    item: NovelStageArtItem,
    busy: Boolean,
    onRetryDirect: () -> Unit,
    onEditAndRetry: () -> Unit,
    onPreview: (String) -> Unit
) {
    val isFailed = item.state == NovelStageArtState.FAILED
    val isGenerating = item.state == NovelStageArtState.GENERATING
    val context = LocalContext.current
    val displayPath by produceState(initialValue = item.imagePath, item.imagePath, item.kind, context) {
        val sourcePath = item.imagePath
        value = if (
            sourcePath.isNullOrBlank() ||
            (item.kind != NovelStageRepository.ASSET_SPRITE && item.kind != NovelStageRepository.ASSET_SPRITE_OUTFIT)
        ) sourcePath else SpriteCutoutCache.resolvePath(context, sourcePath)
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (isFailed) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            0.5.dp,
            when {
                isFailed -> MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
                isGenerating -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.outlineVariant
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val thumbnailPath = displayPath
                if (!thumbnailPath.isNullOrBlank() && File(thumbnailPath).isFile) {
                    AsyncImage(
                        model = File(thumbnailPath),
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).clickable { onPreview(thumbnailPath) }
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val meta = buildList {
                        add(item.state.label)
                        if (item.defaultSize.isNotBlank()) add(item.defaultSize)
                    }.joinToString(" · ")
                    Text(
                        meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            isFailed -> MaterialTheme.colorScheme.error
                            isGenerating || item.state == NovelStageArtState.GENERATED -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                if (isGenerating) CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            }
            if (isFailed && !item.error.isNullOrBlank()) {
                Text(stringResource(R.string.vn_art_board_item_error, item.error), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (item.state == NovelStageArtState.FAILED || item.state == NovelStageArtState.PENDING) {
                    FilledTonalButton(onClick = onRetryDirect, enabled = !busy, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(if (isFailed) R.string.vn_art_board_retry_item else R.string.vn_art_board_draw_item), style = MaterialTheme.typography.labelSmall)
                    }
                }
                OutlinedButton(onClick = onEditAndRetry, enabled = !busy && item.state != NovelStageArtState.DISABLED, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(if (item.state == NovelStageArtState.GENERATED) R.string.vn_art_board_edit_redraw else R.string.vn_art_board_edit_params), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NovelSingleArtRemedyDialog(
    item: NovelStageArtItem,
    onDismiss: () -> Unit,
    onConfirm: (prompt: String?, size: String?) -> Unit
) {
    var promptText by remember(item) { mutableStateOf(item.defaultPrompt) }
    var selectedSize by remember(item) { mutableStateOf(item.defaultSize) }
    val sizeChoices = listOf(
        "" to stringResource(R.string.vn_art_board_dialog_size_default),
        "832x1216" to stringResource(R.string.vn_art_board_dialog_size_portrait),
        "1216x832" to stringResource(R.string.vn_art_board_dialog_size_landscape),
        "1024x1024" to stringResource(R.string.vn_art_board_dialog_size_square)
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.vn_art_board_dialog_title, item.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!item.error.isNullOrBlank()) {
                    Text(stringResource(R.string.vn_art_board_dialog_last_err, item.error), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
                OutlinedTextField(
                    value = promptText,
                    onValueChange = { promptText = it },
                    label = { Text(stringResource(R.string.vn_art_board_dialog_prompt_label)) },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(stringResource(R.string.vn_art_board_dialog_size_label), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    sizeChoices.forEach { (value, label) ->
                        FilterChip(selected = selectedSize == value, onClick = { selectedSize = value }, label = { Text(label) })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(promptText.trim().takeIf(String::isNotBlank), selectedSize.trim().takeIf(String::isNotBlank)) }) {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.vn_art_board_dialog_confirm))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.vn_art_board_dialog_cancel)) } }
    )
}

@Composable
private fun kindLabel(kind: String): String = stringResource(
    when (kind) {
        NovelStageRepository.ASSET_CG -> R.string.vn_art_board_group_cg
        NovelStageRepository.ASSET_BACKGROUND -> R.string.vn_art_board_kind_bg
        NovelStageRepository.ASSET_SPRITE, NovelStageRepository.ASSET_SPRITE_OUTFIT -> R.string.vn_art_board_kind_sprite
        else -> R.string.vn_art_board_summary_idle
    }
)
