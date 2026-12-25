package com.mozhi.reader.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.AnnotationColors
import com.mozhi.reader.core.database.entity.AnnotationEntity
import com.mozhi.reader.core.database.entity.AnnotationStyle
import com.mozhi.reader.core.datastore.PendingReaderFont
import com.mozhi.reader.ui.components.asString

@Composable
internal fun BoxScope.ReaderSelectionMediaStatus(
    state: SelectionMediaUiState,
    palette: ReaderPalette,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onStop: () -> Unit,
    onCancel: () -> Unit,
    onChangeVoice: () -> Unit = {},
    onTuneSentence: () -> Unit = {},
    onOpenSpeakerCard: (String) -> Unit = {},
    onToggleContinuousRead: (() -> Unit)? = null
) {
    val status = state.status ?: return
    val tap = state.tapSpeak
    // 朗读浮条不抢阅读：3 秒没操作就淡到几乎透明，碰一下恢复；合成中保持可见。
    var dimmed by remember { mutableStateOf(false) }
    val alpha by animateFloatAsState(
        targetValue = if (dimmed && !state.isWorking) 0.32f else 1f,
        label = "tapSpeakBarAlpha"
    )
    LaunchedEffect(status, tap?.text, state.isWorking) {
        dimmed = false
        if (!state.isWorking) {
            delay(3_000)
            dimmed = true
        }
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.glassStrong,
        contentColor = palette.onBackground,
        shadowElevation = 0.dp,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(start = 20.dp, end = 20.dp, bottom = bottomPadding)
            .alpha(alpha)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { dimmed = false }
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (state.isWorking) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = palette.accent,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = if (state.isWorking) 9.dp else 0.dp)
            ) {
                Text(status.asString(), style = MaterialTheme.typography.labelMedium)
                if (tap != null) {
                    Text(
                        "${tap.speakerLabel} · ${tap.voiceLabel.asString()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                        modifier = Modifier.clickable {
                            dimmed = false
                            onOpenSpeakerCard(tap.speakerLabel)
                        }
                    )
                }
            }
            if (onToggleContinuousRead != null && (tap != null || state.hasReadingQueue)) {
                val readingContinuously = state.hasReadingQueue && !state.readingPaused
                TextButton(onClick = { dimmed = false; onToggleContinuousRead() }) {
                    Text(
                        androidx.compose.ui.res.stringResource(
                            if (readingContinuously) R.string.reader_speak_continuous_stop
                            else R.string.reader_speak_continuous_start
                        ),
                        color = palette.accent
                    )
                }
            }
            if (tap != null) {
                TextButton(onClick = { dimmed = false; onTuneSentence() }) {
                    Text(androidx.compose.ui.res.stringResource(com.mozhi.reader.R.string.theater_tune_action),
                        color = palette.accent)
                }
                TextButton(onClick = { dimmed = false; onChangeVoice() }) {
                    Text(androidx.compose.ui.res.stringResource(com.mozhi.reader.R.string.reader_speak_change_voice),
                        color = palette.accent)
                }
            }
            TextButton(onClick = if (state.isPlaying) onStop else onCancel) {
                Text(androidx.compose.ui.res.stringResource(
                    if (state.isPlaying) com.mozhi.reader.R.string.reader_speak_stop
                    else com.mozhi.reader.R.string.reader_speak_cancel), color = palette.accent)
            }
        }
    }
}

@Composable
internal fun ReaderTapSentenceOverlays(
    selectionMediaState: SelectionMediaUiState,
    selectionMediaViewModel: ReaderSelectionMediaViewModel,
    tapVoiceCatalog: TapVoiceCatalog?,
    onClearVoiceCatalog: () -> Unit,
    tapTuneRoles: List<com.mozhi.reader.core.database.entity.AudiobookRoleEntity>?,
    onClearTuneRoles: () -> Unit
) {
    tapTuneRoles?.let { roles ->
        val tap = selectionMediaState.tapSpeak
        if (tap == null) {
            onClearTuneRoles()
        } else {
            com.mozhi.reader.feature.listen.SegmentTuneSheet(
                originalText = tap.text,
                roles = roles,
                initialRoleId = tap.roleId,
                initialInstruction = tap.instruction,
                isWorking = selectionMediaState.isWorking,
                progressLabel = selectionMediaState.status?.asString(),
                onDismiss = onClearTuneRoles,
                onRevoice = { roleId, instruction ->
                    selectionMediaViewModel.revoiceTapSentence(roleId, instruction)
                },
                onRevoiceWithPronunciation = { roleId, instruction, pronunciation ->
                    selectionMediaViewModel.revoiceTapSentence(roleId, instruction, pronunciation)
                },
                onCancelRevoice = selectionMediaViewModel::cancelOperation,
                allowSkipRole = false,
                takes = tap.takes,
                adoptedTakeIndex = tap.adoptedTakeIndex,
                onPreviewTake = { take -> selectionMediaViewModel.playCachedSpeech(take.audioPath) },
                onAdoptTake = { idx, take -> selectionMediaViewModel.adoptTapTake(idx, take) }
            )
        }
    }
    tapVoiceCatalog?.let { catalog ->
        val tap = selectionMediaState.tapSpeak
        if (tap == null) {
            onClearVoiceCatalog()
        } else {
            val choices = if (tap.engine == com.mozhi.reader.core.library.AudiobookEngine.SYSTEM) {
                listOf(
                    com.mozhi.reader.ui.components.VoiceChoice(
                        "",
                        stringResource(R.string.reader_speak_follow_default_voice)
                    )
                ) + catalog.system.map {
                    com.mozhi.reader.ui.components.VoiceChoice(it.id, it.name, it.description)
                }
            } else {
                catalog.ai.map {
                    com.mozhi.reader.ui.components.VoiceChoice(it.voiceId, it.displayName, it.tags)
                }.distinctBy { it.id }
            }
            com.mozhi.reader.ui.components.VoiceChoiceDialog(
                title = stringResource(R.string.reader_speak_change_voice_title, tap.speakerLabel),
                choices = choices,
                selectedId = tap.voiceId,
                onSelect = { id ->
                    onClearVoiceCatalog()
                    selectionMediaViewModel.changeTapVoice(id, tap.engine)
                },
                onDismiss = onClearVoiceCatalog
            )
        }
    }
}

@Composable
internal fun BoxScope.ReaderAnnotationInkOverlay(
    annotation: AnnotationEntity?,
    topPx: Int?,
    palette: ReaderPalette,
    onDismiss: () -> Unit,
    onChange: (AnnotationStyle, String) -> Unit
) {
    if (topPx == null) return
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
    )
    if (annotation != null) {
        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset { IntOffset(0, topPx) },
            shape = RoundedCornerShape(17.dp),
            color = palette.glassStrong,
            contentColor = palette.onBackground,
            border = BorderStroke(1.dp, palette.glassBorder),
            shadowElevation = 0.dp
        ) {
            AnnotationStylePanel(
                selectedStyle = AnnotationStyle.fromWire(annotation.style),
                selectedColor = AnnotationColors.normalize(annotation.colorTag),
                palette = palette,
                onChange = onChange
            )
        }
    }
}

@Composable
internal fun ReaderSpeechConfirmDialog(
    text: String?,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    text ?: return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("朗读当前页") },
        text = { Text("将朗读当前页正文（约 ${text.length} 字）。引擎与音色可在「设置 › 语音朗读」调整。") },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }) { Text("开始朗读") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
internal fun ReaderTextEditDialog(
    draft: TextEditDraft?,
    onDismiss: () -> Unit,
    onSave: (TextEditDraft, String) -> Unit
) {
    draft ?: return
    var editedText by remember(draft) { mutableStateOf(draft.originalText) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑选中文本") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "保存后会更新本书本地正文。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = editedText,
                    onValueChange = { editedText = it.take(20_000) },
                    label = { Text("正文") },
                    minLines = 4,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = editedText != draft.originalText,
                onClick = { onSave(draft, editedText) }
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
internal fun ReaderFontImportDialog(
    font: PendingReaderFont?,
    name: String,
    onNameChange: (String) -> Unit,
    onDismiss: (PendingReaderFont) -> Unit,
    onConfirm: (PendingReaderFont, String) -> Unit
) {
    font ?: return
    AlertDialog(
        onDismissRequest = { onDismiss(font) },
        title = { Text("确认导入字体") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "已从 ${font.originalFileName} 识别字体名称，可在保存前修改。",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { onNameChange(it.take(48)) },
                    label = { Text("字体名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { onConfirm(font, name) }) {
                Text("导入并应用")
            }
        },
        dismissButton = { TextButton(onClick = { onDismiss(font) }) { Text("取消") } }
    )
}
