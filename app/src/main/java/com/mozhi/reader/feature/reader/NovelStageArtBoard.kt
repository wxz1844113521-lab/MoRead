package com.mozhi.reader.feature.reader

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.mozhi.reader.ai.novel.NovelMarkDirector
import com.mozhi.reader.ai.novel.NovelStageArtItem
import com.mozhi.reader.ai.novel.NovelStageArtState
import com.mozhi.reader.ai.novel.NovelStageRepository
import com.mozhi.reader.ai.novel.NovelStageStatus
import com.mozhi.reader.core.media.SpriteCutoutCache
import java.io.File
import kotlin.math.roundToInt

/**
 * 视觉小说 / 阅读器共用的高精度生图进度与逐张补救面板：
 * 1. 定量总进度条（已完成 X / Y + 百分比）+ 当前正在生成的任务名称 + 停止控制；
 * 2. 当前使用的出图参数与计费档摘要（如 832x1216 · 23步 · free 免费档）；
 * 3. 分组逐张展示章节 CG、地点背景、角色立绘：支持点击放大、单独重试失败项、改词/改尺寸重画、以及一键仅重试失败。
 */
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
    onPreviewImage: ((String) -> Unit)? = null
) {
    var editingItem by remember { mutableStateOf<NovelStageArtItem?>(null) }
    var internalPreviewPath by remember { mutableStateOf<String?>(null) }
    val showImage: (String) -> Unit = onPreviewImage ?: { path -> internalPreviewPath = path }

    val stateHeadline = when {
        !marking -> "自动整理已关闭（仅按已有整理出图）"
        status == null -> "正在读取本章生图状态…"
        markingWorking -> "正在重新整理章节结构…"
        artWorking || status.generatingArtItem != null ->
            "正在生成：${status.activeTaskLabel ?: status.generatingArtItem?.let { "${kindLabel(it.kind)}「${it.name}」" } ?: "排队中"}"
        status.working -> "后台正在整理或调度出图…"
        status.status == NovelMarkDirector.STATUS_DONE && !status.isCurrentRevision -> "正文已修改，需重新整理"
        status.status == NovelMarkDirector.STATUS_DONE && status.error != null -> "本章可用，上次重整失败：${status.error}"
        status.status == NovelMarkDirector.STATUS_DONE -> "本章已完成整理"
        status.status == NovelMarkDirector.STATUS_FAILED -> "整理失败：${status.error ?: "未知错误"}"
        status.status == "STALE" -> "整理结果已过期"
        else -> "等待整理"
    }

    val totalCount = status?.totalArtItemsCount ?: 0
    val doneCount = status?.completedArtItemsCount ?: 0
    val failedItems = status?.failedArtItems.orEmpty()
    val isDrawingNow = artWorking || status?.generatingArtItem != null
    val progressFraction = when {
        totalCount > 0 -> (doneCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f)
        else -> 0f
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stateHeadline,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (status?.status == NovelMarkDirector.STATUS_FAILED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (isDrawingNow) {
                    TextButton(
                        onClick = onCancelArt,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("停止生图", color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            // 定量总进度条（已完成 X / 总计 Y）
            if (status != null && status.done && totalCount > 0) {
                val pct = (progressFraction * 100f).roundToInt()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "本章出图进度：$doneCount / $totalCount（$pct%）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (failedItems.isNotEmpty()) {
                            Text(
                                text = "失败 ${failedItems.size} 张",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    LinearProgressIndicator(
                        progress = { progressFraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (isDrawingNow) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            } else if (markingWorking || isDrawingNow || status?.working == true) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            if (!billingSummary.isNullOrBlank() || !imageModel.isNullOrBlank() || !markingModel.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (!markingModel.isNullOrBlank()) {
                            Text(
                                "整理模型：$markingModel",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!imageModel.isNullOrBlank()) {
                            Text(
                                "生图模型：$imageModel",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!billingSummary.isNullOrBlank()) {
                            val isAnlasWarning = billingSummary.contains("anlas", ignoreCase = true)
                            Text(
                                "参数策略：$billingSummary",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = if (isAnlasWarning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // 批量整理进度
            val batch = status?.batchState
            if (batch != null && (batch.active || batch.completed > 0)) {
                val prefix = if (batch.active) "批量整理中" else "上次批量整理"
                val failedSuffix = if (batch.failed > 0) " · 失败 ${batch.failed}" else ""
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "$prefix（第 ${batch.startChapterIndex + 1}–${batch.endChapterIndex + 1} 章）：${batch.completed}/${batch.total}$failedSuffix",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (batch.failed > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                    if (batch.active) {
                        TextButton(onClick = onBatchStop, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                            Text("停止批量")
                        }
                    }
                }
                if (batch.active && batch.total > 0) {
                    LinearProgressIndicator(
                        progress = { (batch.completed.toFloat() / batch.total).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (!batch.lastError.isNullOrBlank()) {
                    Text(
                        "最近失败：${batch.lastError}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            // 操作区：补图 + 一键仅重试失败 + 重新整理
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onRefreshArt,
                    enabled = status?.done == true && !markingWorking && !isDrawingNow,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(if (isDrawingNow) "生成中…" else "补画缺失")
                }
                if (failedItems.isNotEmpty()) {
                    FilledTonalButton(
                        onClick = onRetryFailedArt,
                        enabled = status?.done == true && !markingWorking && !isDrawingNow,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("仅重试失败 (${failedItems.size})")
                    }
                }
                OutlinedButton(
                    onClick = onRetryMark,
                    enabled = !markingWorking && !isDrawingNow,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("重整")
                }
            }

            // 逐张素材清单与单张补救卡片
            if (status != null && status.done) {
                val allSections = listOf(
                    "章节 CG" to listOf(status.cgStatus).filter { it.state != NovelStageArtState.NOT_NEEDED },
                    "地点背景" to status.backgrounds,
                    "角色立绘" to status.sprites
                ).filter { it.second.isNotEmpty() }

                if (allSections.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        allSections.forEach { (groupTitle, items) ->
                            Text(
                                text = "$groupTitle（${items.count { it.state == NovelStageArtState.GENERATED }}/${items.size}）",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            items.forEach { item ->
                                NovelArtItemCard(
                                    item = item,
                                    busy = isDrawingNow || markingWorking,
                                    onRetryDirect = {
                                        onRetrySingleArt(item.kind, item.name, null, null)
                                    },
                                    onEditAndRetry = { editingItem = item },
                                    onPreview = { path -> showImage(path) }
                                )
                            }
                        }
                    }
                }
            }

            // 快捷入口行
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (batch?.active != true) {
                    TextButton(onClick = onOpenBatchDialog, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                        Text("批量整理")
                    }
                }
                if (onOpenImageStudio != null) {
                    TextButton(
                        onClick = onOpenImageStudio,
                        enabled = status?.done == true,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("插图工作台")
                    }
                }
                TextButton(onClick = onOpenAiServices, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                    Text("文本模型")
                }
                TextButton(onClick = onOpenImageGenSettings, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                    Text("生图 API")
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
        Dialog(
            onDismissRequest = { internalPreviewPath = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.92f))
                    .clickable { internalPreviewPath = null },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = File(path),
                    contentDescription = "素材预览",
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
            (item.kind != NovelStageRepository.ASSET_SPRITE &&
                item.kind != NovelStageRepository.ASSET_SPRITE_OUTFIT)
        ) {
            sourcePath
        } else {
            SpriteCutoutCache.resolvePath(context, sourcePath)
        }
    }
    val borderColor = when {
        isFailed -> MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
        isGenerating -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (isFailed) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(0.5.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val thumbnailPath = displayPath
                if (!thumbnailPath.isNullOrBlank() && File(thumbnailPath).isFile) {
                    AsyncImage(
                        model = File(thumbnailPath),
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onPreview(thumbnailPath) }
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = buildList {
                        add(item.state.label)
                        if (item.defaultSize.isNotBlank()) add(item.defaultSize)
                    }.joinToString(" · ")
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            isFailed -> MaterialTheme.colorScheme.error
                            isGenerating -> MaterialTheme.colorScheme.primary
                            item.state == NovelStageArtState.GENERATED -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                if (isGenerating) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                }
            }

            if (isFailed && !item.error.isNullOrBlank()) {
                Text(
                    text = "失败原因：${item.error}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (item.state == NovelStageArtState.FAILED || item.state == NovelStageArtState.PENDING) {
                    FilledTonalButton(
                        onClick = onRetryDirect,
                        enabled = !busy,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isFailed) "重试此张" else "生成此张", style = MaterialTheme.typography.labelSmall)
                    }
                }
                OutlinedButton(
                    onClick = onEditAndRetry,
                    enabled = !busy && item.state != NovelStageArtState.DISABLED,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (item.state == NovelStageArtState.GENERATED) "重画/改词" else "改词/改尺寸",
                        style = MaterialTheme.typography.labelSmall
                    )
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
        "" to "沿用默认",
        "832x1216" to "832x1216（竖·free）",
        "1216x832" to "1216x832（横·free）",
        "1024x1024" to "1024x1024（方·free）"
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("单张重画 · ${item.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!item.error.isNullOrBlank()) {
                    Text(
                        "上次报错：${item.error}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                OutlinedTextField(
                    value = promptText,
                    onValueChange = { promptText = it },
                    label = { Text("画面提示词（英文 tags / 场景描写）") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("尺寸选择（全部为 free 免费档安全分辨率）", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    sizeChoices.forEach { (value, label) ->
                        FilterChip(
                            selected = selectedSize == value,
                            onClick = { selectedSize = value },
                            label = { Text(label) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(
                    promptText.trim().takeIf(String::isNotBlank),
                    selectedSize.trim().takeIf(String::isNotBlank)
                )
            }) {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("生成这一张")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

private fun kindLabel(kind: String): String = when (kind) {
    NovelStageRepository.ASSET_CG -> "章节 CG"
    NovelStageRepository.ASSET_BACKGROUND -> "背景"
    NovelStageRepository.ASSET_SPRITE, NovelStageRepository.ASSET_SPRITE_OUTFIT -> "立绘"
    else -> kind
}
