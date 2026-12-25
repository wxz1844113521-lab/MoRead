package com.mozhi.reader.feature.reader.novelvn

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.novel.NovelPendingOutfit
import com.mozhi.reader.ai.novel.NovelStageStatus
import com.mozhi.reader.core.datastore.NovelArtMode
import com.mozhi.reader.core.datastore.NovelOutfitPolicy
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.core.speech.NarrationStyle
import com.mozhi.reader.feature.reader.NovelStageArtBoard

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
    narrationStyle: NarrationStyle? = null,
    onNarrationStyleChange: ((NarrationStyle) -> Unit)? = null,
    ambientSummary: String? = null,
    onOpenAmbient: (() -> Unit)? = null,
    onOutfitPolicyChange: (NovelOutfitPolicy) -> Unit = {},
    onSetPreferredOutfit: (characterKey: String, signature: String?) -> Unit = { _, _ -> },
    initiallyArtDetailsExpanded: Boolean = false,
    initiallySwitchesExpanded: Boolean = false
) {
    var showBatchDialog by remember { mutableStateOf(false) }
    var showWardrobeSheet by remember { mutableStateOf(false) }
    var switchesExpanded by remember { mutableStateOf(initiallySwitchesExpanded) }
    val chapterOutfits = status?.currentChapterOutfits.orEmpty()
    val wardrobeEntries = status?.wardrobeCharacters.orEmpty()

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(stringResource(R.string.vn_panel_title), style = MaterialTheme.typography.titleMedium)

        VnPlaybackSettings(
            settings = settings,
            onTypewriterChange = onTypewriterChange,
            onTypingSpeedChange = onTypingSpeedChange,
            onAutoSpeedChange = onAutoSpeedChange,
            onFullscreenChange = onFullscreenChange,
            onMotionChange = onMotionChange,
            onEnsembleChange = onEnsembleChange,
            onTextSizeChange = onTextSizeChange,
            onVoiceFollowChange = onVoiceFollowChange,
            narrationStyle = narrationStyle,
            onNarrationStyleChange = onNarrationStyleChange,
            ambientSummary = ambientSummary,
            onOpenAmbient = onOpenAmbient
        )

        // 本章新装扮：安静按需点画，无「沿用现有」按钮，翻章自动归档入衣柜。
        VnChapterOutfitStrip(
            outfits = chapterOutfits,
            handlingSignature = state.handlingOutfitSignature,
            onDrawOutfit = onConfirmOutfit
        )

        // 角色衣柜入口：全书已整理装扮与已画服装立绘集中管理。
        VnWardrobeEntryRow(
            entries = wardrobeEntries,
            onClick = { showWardrobeSheet = true }
        )

        NovelStageArtBoard(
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
            onPreviewImage = onPreviewImage,
            initiallyExpanded = initiallyArtDetailsExpanded
        )

        VnArtSwitchesAccordion(
            settings = settings,
            expanded = switchesExpanded,
            onToggleExpanded = { switchesExpanded = !switchesExpanded },
            onBackgroundModeChange = onBackgroundModeChange,
            onSpriteModeChange = onSpriteModeChange,
            onCgChange = onCgChange,
            onMarkingChange = onMarkingChange,
            onPregenerateChange = onPregenerateChange,
            onOutfitPolicyChange = onOutfitPolicyChange
        )

        HorizontalDivider()
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(bottom = 16.dp)
        ) {
            OutlinedButton(onClick = onOpenAiServices, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.vn_panel_ai_services))
            }
            OutlinedButton(onClick = onOpenImageGenSettings, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.vn_panel_image_api))
            }
        }
    }

    if (showWardrobeSheet) {
        VnCharacterWardrobeSheet(
            entries = wardrobeEntries,
            handlingSignature = state.handlingOutfitSignature,
            onDismiss = { showWardrobeSheet = false },
            onDrawOutfit = onConfirmOutfit,
            onSelectPreferred = onSetPreferredOutfit,
            onPreviewImage = onPreviewImage
        )
    }

    if (showBatchDialog) {
        var fromText by remember { mutableStateOf("${state.chapterIndex + 1}") }
        var toText by remember { mutableStateOf("${minOf(state.chapters.size, state.chapterIndex + 5)}") }
        var withArt by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showBatchDialog = false },
            title = { Text(stringResource(R.string.vn_batch_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        fromText,
                        { fromText = it.filter(Char::isDigit) },
                        label = { Text(stringResource(R.string.vn_batch_from_label)) },
                        singleLine = true
                    )
                    OutlinedTextField(
                        toText,
                        { toText = it.filter(Char::isDigit) },
                        label = { Text(stringResource(R.string.vn_batch_to_label, state.chapters.size)) },
                        singleLine = true
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = withArt, onCheckedChange = { withArt = it })
                        Text(stringResource(R.string.vn_batch_with_art))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val f = ((fromText.toIntOrNull() ?: 1) - 1).coerceIn(0, state.chapters.lastIndex.coerceAtLeast(0))
                    val t = ((toText.toIntOrNull() ?: (f + 1)) - 1).coerceIn(f, state.chapters.lastIndex.coerceAtLeast(0))
                    showBatchDialog = false
                    onBatchMark(f, t, withArt)
                }) { Text(stringResource(R.string.vn_batch_start)) }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDialog = false }) {
                    Text(stringResource(R.string.vn_art_board_dialog_cancel))
                }
            }
        )
    }
}
