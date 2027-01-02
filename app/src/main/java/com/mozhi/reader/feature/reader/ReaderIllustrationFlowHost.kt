package com.mozhi.reader.feature.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.mozhi.reader.R
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.IllustrationLiveProgressStore
import com.mozhi.reader.core.media.LinkedDirectorModes
import com.mozhi.reader.feature.illustrationv2.center.CharacterQuickEditSheet
import com.mozhi.reader.feature.illustrationv2.center.stylePresetName
import kotlinx.coroutines.launch

/** Resolves displayed reader ranges into [SelectedPassage]s and opens the Selection Direct sheet. */
internal suspend fun openSelectionDirectForRanges(
    bookId: Long,
    chapterIndex: Int,
    ranges: List<IntRange>,
    viewModel: ReaderViewModel,
    directViewModel: ReaderSelectionDirectViewModel
) {
    val request = viewModel.illustrationRequestForDisplayed(bookId, chapterIndex, ranges) ?: return
    val passages = request.passages.map {
        SelectedPassage(
            id = it.id,
            chapterIndex = request.chapterIndex,
            startOffset = it.startOffset,
            endOffset = it.endOffset,
            text = it.text,
            stableAnchor = it.stableAnchorJson
        )
    }
    directViewModel.openForPassages(bookId, request.chapterIndex, passages)
}

/**
 * Hosts the Selection Direct bottom sheet, character quick-edit sheet, style/scheme pickers,
 * and uncensored-model configuration prompt. Reused by both ReaderScreen and CompanionChatPane.
 */
@Composable
internal fun ReaderSelectionDirectDialogHost(
    directViewModel: ReaderSelectionDirectViewModel,
    palette: ReaderPalette?,
    onOpenImageGenSettings: () -> Unit,
    snackbarHostState: SnackbarHostState? = null
) {
    val state by directViewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(state.embedTick) {
        if (state.embedTick > 0) {
            snackbarHostState?.showSnackbar(context.getString(R.string.v139_direct_embed_done))
        }
    }
    LaunchedEffect(state.errorMessage) {
        val msg = state.errorMessage
        if (!msg.isNullOrBlank() && !state.uncensoredMissingDialog) {
            snackbarHostState?.showSnackbar(msg)
            directViewModel.clearError()
        }
    }

    if (state.visible && !state.sheet.draftConfirmOpen) {
        ReaderSelectionDirectSheet(
            state = state.sheet,
            palette = palette,
            onDismiss = directViewModel::dismiss,
            onToggleNsfw = directViewModel::toggleNsfw,
            onToggleHighFidelity = directViewModel::toggleHighFidelity,
            onOpenUncensoredConfig = onOpenImageGenSettings,
            onToggleCharacter = directViewModel::toggleCharacter,
            onEditCharacter = directViewModel::openCharacterEdit,
            onDraftPositiveChange = directViewModel::updateDraftPositive,
            onDraftNegativeChange = directViewModel::updateDraftNegative,
            onDraftCharacterPromptChange = directViewModel::updateDraftCharacterPrompt,
            onClearDraft = directViewModel::clearDraft,
            onClickDraftPrompt = directViewModel::draftPrompt,
            onClickGenerate = directViewModel::generate,
            onClickStyle = directViewModel::openStylePicker,
            onClickScheme = directViewModel::openSchemePicker,
            onSelectGateMode = directViewModel::setGateMode,
            onSelectPanelMode = directViewModel::setPanelMode,
            onCancelBusy = directViewModel::cancelBusy
        )
    }

    if (state.visible && state.sheet.draftConfirmOpen) {
        SelectionDirectDraftConfirmDialog(
            state = state.sheet,
            palette = palette,
            onBack = directViewModel::closeDraftConfirm,
            onClose = directViewModel::dismiss,
            onPanelModeChange = directViewModel::setPanelMode,
            onChineseOverviewChange = directViewModel::updateDraftChineseOverview,
            onChinesePanelChange = directViewModel::updateDraftChinesePanel,
            onPositiveChange = directViewModel::updateDraftPositive,
            onNegativeChange = directViewModel::updateDraftNegative,
            onQuickTweak = directViewModel::applyQuickTweakAndRedraft,
            onRedraft = directViewModel::draftPrompt,
            onCancelBusy = directViewModel::cancelBusy,
            onConfirmGenerate = directViewModel::generate
        )
    }

    state.editingCharacter?.let { draft ->
        CharacterQuickEditSheet(
            draft = draft,
            onDismiss = directViewModel::dismissCharacterEdit,
            onSave = directViewModel::saveCharacterEdit
        )
    }

    if (state.stylePickerOpen) {
        AlertDialog(
            onDismissRequest = directViewModel::dismissStylePicker,
            title = { Text(stringResource(R.string.v139_direct_pick_style_title)) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    PickerRow(
                        label = stringResource(R.string.v139_direct_style_follow_book),
                        selected = state.selectedStyleId == null,
                        onClick = { directViewModel.selectStyle(null) }
                    )
                    state.availableStyles.forEach { preset ->
                        PickerRow(
                            label = stylePresetName(preset),
                            selected = state.selectedStyleId == preset.id,
                            onClick = { directViewModel.selectStyle(preset.id) }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = directViewModel::dismissStylePicker) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (state.schemePickerOpen) {
        AlertDialog(
            onDismissRequest = directViewModel::dismissSchemePicker,
            title = { Text(stringResource(R.string.v139_direct_pick_scheme_title)) },
            text = {
                if (state.availableSchemes.isEmpty()) {
                    Text(
                        text = stringResource(R.string.v146_direct_scheme_empty_desc),
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else {
                    Column(
                        modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        state.availableSchemes.forEach { preset ->
                            PickerRow(
                                label = preset.name,
                                selected = state.selectedSchemeId == preset.id,
                                onClick = { directViewModel.selectScheme(preset.id) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                if (state.availableSchemes.isEmpty()) {
                    TextButton(onClick = {
                        directViewModel.dismissSchemePicker()
                        onOpenImageGenSettings()
                    }) {
                        Text(stringResource(R.string.v146_go_config_image_api))
                    }
                } else {
                    TextButton(onClick = directViewModel::dismissSchemePicker) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            },
            dismissButton = if (state.availableSchemes.isEmpty()) {
                {
                    TextButton(onClick = directViewModel::dismissSchemePicker) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            } else null
        )
    }

    if (state.uncensoredMissingDialog) {
        AlertDialog(
            onDismissRequest = directViewModel::dismissUncensoredMissingDialog,
            title = { Text(stringResource(R.string.v139_direct_uncensored_dialog_title)) },
            text = { Text(stringResource(R.string.v139_direct_uncensored_dialog_desc)) },
            confirmButton = {
                TextButton(onClick = {
                    directViewModel.dismissUncensoredMissingDialog()
                    onOpenImageGenSettings()
                }) { Text(stringResource(R.string.v139_direct_nsfw_go_config)) }
            },
            dismissButton = {
                TextButton(onClick = directViewModel::dismissUncensoredMissingDialog) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

/** Hosts the live-data Quick Illustration Panel together with the Selection Direct flow. */
@Composable
internal fun ReaderIllustrationFlowHost(
    bookId: Long,
    chapterIndex: Int,
    chapterTitle: String,
    artEmbedded: Boolean,
    quickPanelVisible: Boolean,
    onDismissQuickPanel: () -> Unit,
    onStartSelectPassage: () -> Unit,
    onIllustrateChapter: () -> Unit,
    onOpenStudio: () -> Unit,
    onOpenCharacters: () -> Unit = onOpenStudio,
    onOpenQueue: (() -> Unit)? = null,
    onOpenImageGenSettings: () -> Unit,
    onArtEmbeddedChange: () -> Unit,
    policy: IllustrationAutomationPolicy,
    onPolicyChange: (IllustrationAutomationPolicy) -> Unit,
    tasks: List<IllustrationAutomationTask>,
    onCancelTask: (IllustrationAutomationTask) -> Unit,
    illustrationDisplayMode: IllustrationDisplayMode,
    onIllustrationDisplayModeChange: (IllustrationDisplayMode) -> Unit,
    onStartBatch: (Int) -> Unit,
    onRetryChapter: (Int) -> Unit,
    onReviewChapter: ((Int) -> Unit)? = null,
    onJumpToOffset: (Int, Int) -> Unit,
    visibleIllustrationsCount: Int,
    palette: ReaderPalette?,
    snackbarHostState: SnackbarHostState,
    directViewModel: ReaderSelectionDirectViewModel,
    executionViewModel: IllustrationExecutionSettingsViewModel = hiltViewModel(),
    chapterTitles: Map<Int, String> = emptyMap()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val execution by executionViewModel.state.collectAsStateWithLifecycle()
    val liveProgressMap by IllustrationLiveProgressStore.state.collectAsStateWithLifecycle()
    var liveSnapshot by remember(bookId, chapterIndex) { mutableStateOf(QuickPanelLiveSnapshot()) }
    var refreshNonce by remember { mutableIntStateOf(0) }
    var schemePickerSnapshot by remember { mutableStateOf<ReaderRecipePickerSnapshot?>(null) }
    var directorPickerSnapshot by remember { mutableStateOf<ReaderRecipePickerSnapshot?>(null) }

    val taskKey = remember(tasks, chapterIndex) {
        tasks.filter { it.chapterIndex == chapterIndex }.joinToString("|") { "${it.id}:${it.status}:${it.updatedAt}" }
    }
    LaunchedEffect(quickPanelVisible, bookId, chapterIndex, taskKey, visibleIllustrationsCount, refreshNonce) {
        if (quickPanelVisible && bookId > 0L && chapterIndex >= 0) {
            runCatching { directViewModel.loadQuickPanelLiveState(bookId, chapterIndex) }
                .onSuccess { liveSnapshot = it }
        }
    }

    if (quickPanelVisible) {
        val readerStyleControl = rememberReaderStylePresetControl(bookId, visible = true)
        ReaderIllustrationQuickPanel(
            chapterTitle = chapterTitle,
            artEmbedded = artEmbedded,
            onDismiss = onDismissQuickPanel,
            onSelectPassage = onStartSelectPassage,
            onIllustrateChapter = onIllustrateChapter,
            onOpenStudio = onOpenStudio,
            onArtEmbeddedChange = onArtEmbeddedChange,
            policy = policy,
            onPolicyChange = onPolicyChange,
            tasks = tasks,
            onCancelTask = onCancelTask,
            illustrationDisplayMode = illustrationDisplayMode,
            onIllustrationDisplayModeChange = onIllustrationDisplayModeChange,
            chapterIndex = chapterIndex,
            onStartBatch = onStartBatch,
            onRetryUnfinished = { onRetryChapter(chapterIndex) },
            onRetryChapter = { idx ->
                onDismissQuickPanel()
                onRetryChapter(idx)
            },
            onReviewChapter = { idx ->
                onDismissQuickPanel()
                onReviewChapter?.invoke(idx) ?: onOpenStudio()
            },
            stylePresets = readerStyleControl.presets,
            activeStyleId = readerStyleControl.activeStyleId,
            onSelectStylePreset = {
                readerStyleControl.onSelect(it)
                refreshNonce++
            },
            palette = palette,
            recipeState = liveSnapshot.recipe,
            liveShots = liveSnapshot.shots,
            onJumpToShot = { shot ->
                onDismissQuickPanel()
                onJumpToOffset(chapterIndex, shot.charOffset)
            },
            onRetryShot = {
                onDismissQuickPanel()
                onRetryChapter(chapterIndex)
            },
            onSwitchBuiltinAndRetry = {
                scope.launch {
                    directViewModel.switchToBuiltinMode()
                    onDismissQuickPanel()
                    onRetryChapter(chapterIndex)
                    snackbarHostState.showSnackbar(context.getString(R.string.v139_quick_switched_builtin_toast))
                }
            },
            onToggleDirectorMode = {
                scope.launch {
                    val toggled = directViewModel.toggleDirectorMode()
                    if (toggled) refreshNonce++ else {
                        onDismissQuickPanel()
                        onOpenStudio()
                    }
                }
            },
            maxShotsPerChapter = execution.maxShotsPerChapter,
            onMaxShotsPerChapterChange = executionViewModel::setMaxShotsPerChapter,
            autoComicStrategy = execution.autoComicStrategy,
            onAutoComicStrategyChange = executionViewModel::setAutoComicStrategy,
            chapterTitles = chapterTitles,
            bookId = bookId,
            liveProgressMap = liveProgressMap,
            onClickScheme = {
                scope.launch {
                    schemePickerSnapshot = directViewModel.loadRecipePickerSnapshot()
                }
            },
            onClickMode = {
                scope.launch {
                    directorPickerSnapshot = directViewModel.loadRecipePickerSnapshot()
                }
            },
            onClickCharacters = {
                onDismissQuickPanel()
                onOpenCharacters()
            },
            onOpenQueue = onOpenQueue
        )
    }

    schemePickerSnapshot?.let { picker ->
        ReaderSchemePickerSheet(
            schemes = picker.schemes,
            activeSchemeId = picker.activeSchemeId,
            palette = palette,
            onDismiss = { schemePickerSnapshot = null },
            onSelectScheme = { chosen ->
                schemePickerSnapshot = null
                scope.launch {
                    val linked = directViewModel.applySchemeInPlace(bookId, chosen.id)
                    refreshNonce++
                    val message = buildString {
                        append(context.getString(R.string.v1398_reader_scheme_switched, chosen.name))
                        val linkedParts = buildList {
                            linked.appliedStyleName?.let { add(it) }
                            linked.appliedDirectorName?.let { raw ->
                                add(
                                    if (raw == LinkedDirectorModes.BUILTIN) context.getString(R.string.v139_recipe_mode_builtin)
                                    else raw
                                )
                            }
                        }
                        if (linkedParts.isNotEmpty()) {
                            append(" · ")
                            append(context.getString(R.string.v1398_reader_scheme_linked_applied, linkedParts.joinToString(" / ")))
                        }
                    }
                    snackbarHostState.showSnackbar(message)
                }
            },
            onManageSchemes = {
                schemePickerSnapshot = null
                onDismissQuickPanel()
                onOpenImageGenSettings()
            }
        )
    }

    directorPickerSnapshot?.let { picker ->
        ReaderDirectorPickerSheet(
            snapshot = picker,
            palette = palette,
            onDismiss = { directorPickerSnapshot = null },
            onSelectStPreset = { id ->
                directorPickerSnapshot = null
                scope.launch {
                    directViewModel.selectStDirectorPreset(id)
                    refreshNonce++
                }
            },
            onSelectSingleDirector = { id, follow ->
                directorPickerSnapshot = null
                scope.launch {
                    directViewModel.selectSingleDirectorPreset(id, follow)
                    refreshNonce++
                }
            }
        )
    }

    ReaderSelectionDirectDialogHost(
        directViewModel = directViewModel,
        palette = palette,
        onOpenImageGenSettings = onOpenImageGenSettings,
        snackbarHostState = snackbarHostState
    )
}

@Composable
private fun PickerRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (selected) Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary)
    }
}

internal suspend fun showImageConfigActionSnackbar(
    snackbarHostState: SnackbarHostState,
    context: android.content.Context,
    message: String,
    onOpenImageGenSettings: () -> Unit
) {
    val outcome = snackbarHostState.showSnackbar(
        message = message,
        actionLabel = context.getString(R.string.v146_go_config_image_api),
        duration = androidx.compose.material3.SnackbarDuration.Long
    )
    if (outcome == androidx.compose.material3.SnackbarResult.ActionPerformed) onOpenImageGenSettings()
}
