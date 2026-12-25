package com.mozhi.reader.feature.reader.novelvn

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mozhi.reader.R
import com.mozhi.reader.ai.novel.NovelPendingOutfit
import com.mozhi.reader.ai.novel.NovelStageStatus
import com.mozhi.reader.core.datastore.NovelArtMode
import com.mozhi.reader.core.datastore.StageSettings

@Composable
internal fun VnControlSheet(
    state: NovelVnUiState,
    settings: StageSettings,
    status: NovelStageStatus?,
    billingSummary: String,
    onRefreshArt: () -> Unit,
    onRetrySingleArt: (String, String, String?, String?) -> Unit,
    onRetryFailedArt: () -> Unit,
    onCancelArt: () -> Unit,
    onRetryMark: () -> Unit,
    onConfirmOutfit: (NovelPendingOutfit) -> Unit,
    onIgnoreOutfit: (NovelPendingOutfit) -> Unit,
    onBackgroundModeChange: (NovelArtMode) -> Unit,
    onSpriteModeChange: (NovelArtMode) -> Unit,
    onCgChange: (Boolean) -> Unit,
    onMarkingChange: (Boolean) -> Unit,
    onPregenerateChange: (Boolean) -> Unit,
    onBatchMark: (Int, Int, Boolean) -> Unit,
    onStopBatch: () -> Unit,
    onOpenAiServices: () -> Unit,
    onOpenImageGenSettings: () -> Unit,
    onPreviewImage: (String) -> Unit,
    onTypewriterChange: (Boolean) -> Unit,
    onTypingSpeedChange: (Float) -> Unit,
    onAutoSpeedChange: (Float) -> Unit,
    onFullscreenChange: (Boolean) -> Unit,
    onMotionChange: (Boolean) -> Unit,
    onEnsembleChange: (Boolean) -> Unit,
    onTextSizeChange: (Float) -> Unit,
    onVoiceFollowChange: ((Boolean) -> Unit)? = null,
    narrationStyle: com.mozhi.reader.core.speech.NarrationStyle? = null,
    onNarrationStyleChange: ((com.mozhi.reader.core.speech.NarrationStyle) -> Unit)? = null,
    ambientSummary: String? = null,
    onOpenAmbient: (() -> Unit)? = null
) {
    var showBatchDialog by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("视觉小说控制面板", style = MaterialTheme.typography.titleMedium)

        VnPlaybackSettings(settings, onTypewriterChange, onTypingSpeedChange, onAutoSpeedChange,
            onFullscreenChange, onMotionChange, onEnsembleChange, onTextSizeChange,
            onVoiceFollowChange = onVoiceFollowChange,
            narrationStyle = narrationStyle,
            onNarrationStyleChange = onNarrationStyleChange,
            ambientSummary = ambientSummary,
            onOpenAmbient = onOpenAmbient)

        // 待确认新服装变更（用户决定是否花额度生成）
        val outfits = status?.pendingOutfits.orEmpty()
        if (outfits.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("检测到角色更换了新服装（由你决定是否生成新立绘）", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    outfits.forEach { pending ->
                        val busy = state.handlingOutfitSignature == pending.signature
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                "${pending.characterName}（第 ${pending.chapterIndex + 1} 章）",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(pending.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { onConfirmOutfit(pending) },
                                    enabled = state.handlingOutfitSignature == null,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Text(if (busy) "生成中…" else "生成新服装立绘", fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = { onIgnoreOutfit(pending) },
                                    enabled = state.handlingOutfitSignature == null,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Text("沿用现有立绘", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 本章精细化出图进度、参数摘要与逐张重试面板
        com.mozhi.reader.feature.reader.NovelStageArtBoard(
            status = status,
            marking = settings.novelMarking,
            markingWorking = state.markingWorking,
            artWorking = state.artWorking,
            billingSummary = billingSummary,
            onRefreshArt = onRefreshArt,
            onRetrySingleArt = onRetrySingleArt,
            onRetryFailedArt = onRetryFailedArt,
            onCancelArt = onCancelArt,
            onRetryMark = onRetryMark,
            onOpenBatchDialog = { showBatchDialog = true },
            onBatchStop = onStopBatch,
            onOpenImageStudio = null,
            onOpenAiServices = onOpenAiServices,
            onOpenImageGenSettings = onOpenImageGenSettings,
            onPreviewImage = onPreviewImage
        )

        HorizontalDivider()
        Text("独立生图开关", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        VnArtModeRow("地点背景生成", settings.novelBackgroundMode, onBackgroundModeChange)
        VnArtModeRow("角色立绘生成", settings.novelSpriteMode, onSpriteModeChange)
        VnSwitchRow("章节 CG 生成", "挑出高光一幕生成并嵌进正文与图库", settings.novelCg, onCgChange)
        VnSwitchRow("自动整理章节", "进入新章或翻章时自动识别对白、地点与新服装", settings.novelMarking, onMarkingChange)
        VnSwitchRow("提前补画素材", "连同提前整理章节一起补齐缺失图片", settings.novelPregenerateArt, onPregenerateChange)

        HorizontalDivider()
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 16.dp)) {
            OutlinedButton(onClick = onOpenAiServices, modifier = Modifier.weight(1f)) {
                Text("AI 服务分配")
            }
            OutlinedButton(onClick = onOpenImageGenSettings, modifier = Modifier.weight(1f)) {
                Text("生图 API 设置")
            }
        }
    }

    if (showBatchDialog) {
        var fromText by remember { mutableStateOf("${state.chapterIndex + 1}") }
        var toText by remember { mutableStateOf("${minOf(state.chapters.size, state.chapterIndex + 5)}") }
        var withArt by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showBatchDialog = false },
            title = { Text("批量整理章节范围") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(fromText, { fromText = it.filter(Char::isDigit) }, label = { Text("起始章（1 起）") }, singleLine = true)
                    OutlinedTextField(toText, { toText = it.filter(Char::isDigit) }, label = { Text("结束章（共 ${state.chapters.size} 章）") }, singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = withArt, onCheckedChange = { withArt = it })
                        Text("同时补画已开启的素材开关")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val f = ((fromText.toIntOrNull() ?: 1) - 1).coerceIn(0, state.chapters.lastIndex.coerceAtLeast(0))
                    val t = ((toText.toIntOrNull() ?: (f + 1)) - 1).coerceIn(f, state.chapters.lastIndex.coerceAtLeast(0))
                    showBatchDialog = false
                    onBatchMark(f, t, withArt)
                }) { Text("开始") }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDialog = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun VnArtModeRow(label: String, current: NovelArtMode, onSelect: (NovelArtMode) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(
                NovelArtMode.OFF to "关闭",
                NovelArtMode.VISUAL_NOVEL_ONLY to "仅视觉小说",
                NovelArtMode.ALWAYS to "始终生成"
            ).forEach { (mode, title) ->
                FilterChip(
                    selected = current == mode,
                    onClick = { onSelect(mode) },
                    label = { Text(title, fontSize = 11.sp) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun VnSwitchRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
