package com.mozhi.reader.feature.illustrationv2.center

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.ai.illustrationv2.SessionStatus
import com.mozhi.reader.ai.illustrationv2.ShotStatus as SessionShotStatus
import com.mozhi.reader.core.illustration.automation.IllustrationLiveProgressStore
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.StylePresetStore
import com.mozhi.reader.feature.illustrationv2.IllustrationNotice
import com.mozhi.reader.feature.illustrationv2.ShotStatus
import com.mozhi.reader.feature.illustrationv2.host.IllustrationHostState
import com.mozhi.reader.feature.illustrationv2.host.NovelAiIllustrationViewModel
import com.mozhi.reader.feature.illustrationv2.host.clearChapterSession
import com.mozhi.reader.feature.illustrationv2.host.deleteShot
import com.mozhi.reader.feature.illustrationv2.host.needsSnapshotUpdate
import com.mozhi.reader.feature.illustrationv2.host.pickChapterWithGlobalLimit
import com.mozhi.reader.feature.illustrationv2.host.toIllustrationUi
import com.mozhi.reader.feature.reader.ReaderIllustrationPassage
import com.mozhi.reader.feature.reader.ReaderIllustrationRequest
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryViewModel
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class CenterConfirmation(
    val message: Int,
    val unknown: Boolean = false,
    val generation: CenterGenerationPlan? = null,
    val action: () -> Unit
)

/**
 * Refactored studio creation tab: replaces the old 5-step progress rail with the single-page
 * [IllustrationStoryboardFeed] + in-place [CharacterQuickEditSheet].
 */
@Composable
internal fun IllustrationCenterCreateSection(
    center: IllustrationCenterState,
    state: IllustrationHostState,
    viewModel: NovelAiIllustrationViewModel,
    characterViewModel: ReaderCharacterLibraryViewModel,
    chapterDialog: Boolean,
    chapterPlanLimit: Int,
    onChapterPlanLimit: (Int) -> Unit,
    chapterPlanPrepare: Boolean,
    onChapterPlanPrepare: (Boolean) -> Unit,
    onChapterDialog: (Boolean) -> Unit,
    onOpenSection: (IllustrationCenterSection) -> Unit,
    focusSelectionKey: String? = null,
    onFocusSelectionConsumed: () -> Unit = {},
    onDetailOpenChange: (Boolean) -> Unit = {},
    embedded: Boolean = false,
    onCancelAutomationTask: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val session = state.session
    val changed = state.needsSnapshotUpdate()
    var selectedVersions by remember { mutableStateOf(emptyMap<String, String>()) }
    val uiShots = session?.shots?.sortedBy { it.order }?.map { shot ->
        val passage = session.input.passages.firstOrNull { it.id in shot.passageIds }
        shot.toIllustrationUi(
            session, selectedVersions[shot.id], state.liveInput, state.busy,
            context.getString(R.string.iv2_host_shot_number, shot.order + 1),
            context.getString(R.string.iv2_host_anchor, passage?.startOffset ?: 0, passage?.endOffset ?: 0),
            candidateLabel = { number -> context.getString(R.string.iv2_candidate_label, number) },
            forceStale = changed
        ).let {
            val notices = if (shot.status == SessionShotStatus.PAUSED) {
                it.notices.map { notice -> notice.copy(blocking = false) }
            } else it.notices
            it.copy(notices = notices + listOfNotNull(state.error?.let { error -> IllustrationNotice(error) }))
        }
    }.orEmpty()

    var activeShotId by remember { mutableStateOf<String?>(null) }
    var editingShotId by remember { mutableStateOf<String?>(null) }
    var reconcilingShotId by remember { mutableStateOf<String?>(null) }
    var confirmation by remember(session?.id) { mutableStateOf<CenterConfirmation?>(null) }
    var quickEditDraft by remember { mutableStateOf<CharacterQuickEditDraft?>(null) }
    var passagePickerOpen by remember { mutableStateOf(false) }
    var clearConfirmOpen by remember { mutableStateOf(false) }
    var takeoverConfirmTaskId by remember { mutableStateOf<String?>(null) }
    var activeStylePreset by remember(center.bookId) { mutableStateOf<StylePreset?>(null) }
    val liveMap by IllustrationLiveProgressStore.state.collectAsStateWithLifecycle()
    val liveProgress = remember(liveMap, center.bookId, center.chapterIndex) {
        if (center.bookId > 0L && center.chapterIndex >= 0) liveMap[center.bookId to center.chapterIndex] else null
    }
    val activeChapterTask = remember(center.automationTasks, center.chapterIndex) {
        activeChapterAutomationTask(center.automationTasks, center.chapterIndex)
    }
    val triggerPlanChapter: () -> Unit = {
        activeShotId = null
        if (activeChapterTask != null && onCancelAutomationTask != null) {
            takeoverConfirmTaskId = activeChapterTask.id
        } else {
            viewModel.pickChapterWithGlobalLimit()
        }
    }
    LaunchedEffect(center.bookId) {
        activeStylePreset = withContext(Dispatchers.IO) {
            runCatching {
                StylePresetStore(File(context.filesDir, "nai-vision/style-presets-v1.json"))
                    .activeStyleForBook(center.bookId)
            }.getOrNull()
        }
    }
    val activeStyleName = activeStylePreset?.let { stylePresetName(it) }.orEmpty()

    LaunchedEffect(focusSelectionKey) {
        if (!focusSelectionKey.isNullOrBlank()) onFocusSelectionConsumed()
    }
    LaunchedEffect(activeShotId != null) { onDetailOpenChange(activeShotId != null) }
    DisposableEffect(Unit) { onDispose { onDetailOpenChange(false) } }

    if (!center.hasBook) {
        CenterNeedBook(onOpenSection)
        return
    }

    // Avoid flashing fake empty defaults ("builtin / unset scheme / 0 characters / 0 shots")
    // before createViewModel.open(...) finishes its first chapter load.
    if (state.chapter == null && state.error == null) {
        Box(
            Modifier.fillMaxWidth().padding(vertical = 72.dp).testTag("center-create-loading"),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.material3.CircularProgressIndicator()
        }
        return
    }

    LaunchedEffect(chapterDialog) {
        if (chapterDialog) {
            onChapterDialog(false)
            triggerPlanChapter()
        }
    }

    activeShotId?.let { id ->
        val shot = uiShots.firstOrNull { it.id == id }
        if (shot == null) {
            activeShotId = null
        } else {
            BackHandler { activeShotId = null }
            IllustrationCenterShotDetail(
                shot = shot, busy = state.busy, embedded = embedded,
                onBack = { activeShotId = null },
                onSelectVersion = { versionId -> selectedVersions = selectedVersions + (id to versionId) },
                onCandidateSelected = { versionId, index -> viewModel.selectCandidate(id, versionId, index) },
                onAnalyze = { viewModel.analyzeShot(id) },
                onRedraw = { viewModel.analyzeShot(id, true) },
                onApprove = { viewModel.approve(id) },
                onEditPrompt = { editingShotId = id },
                onGenerate = { viewModel.generate(listOf(id)) },
                onAdopt = { versionId, candidateIndex -> viewModel.adopt(id, versionId, candidateIndex) },
                onRetryUnknown = { viewModel.retryUnknownAsNewVersion(id) },
                onResolvePending = { reconcilingShotId = id; viewModel.inspectPending(id) }
            )
            if (clearConfirmOpen) {
        AlertDialog(
            onDismissRequest = { clearConfirmOpen = false },
            title = { Text(stringResource(R.string.v139_studio_clear_all_title)) },
            text = { Text(stringResource(R.string.v139_studio_clear_all_desc)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        clearConfirmOpen = false
                        activeShotId = null
                        viewModel.clearChapterSession()
                    },
                    modifier = Modifier.testTag("studio-clear-confirm")
                ) {
                    Text(
                        stringResource(R.string.v139_studio_clear_all_confirm),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { clearConfirmOpen = false }) {
                    Text(stringResource(R.string.v139_wheel_cancel))
                }
            }
        )
    }

    CenterShotDialogs(
                state, uiShots, viewModel, confirmation, { confirmation = null },
                editingShotId, { editingShotId = null }, reconcilingShotId, { reconcilingShotId = null }
            )
            return
        }
    }

    val chapter = state.chapter
    val scheme = chapter?.schemes?.firstOrNull { it.id == state.schemeId }
    val running = session?.status == SessionStatus.RUNNING
    val generatableIds = uiShots
        .filter { it.status != ShotStatus.ADOPTED && (it.canGenerate || (it.canReview && !it.promptDraft)) }
        .map { it.id }
    val adoptableCount = uiShots.count { it.status == ShotStatus.CANDIDATE }
    val allAdopted = uiShots.isNotEmpty() && uiShots.all { it.status == ShotStatus.ADOPTED }

    val primaryAction = when {
        running -> StoryboardPrimaryAction(StoryboardPrimaryActionKind.PAUSE)
        adoptableCount > 0 -> StoryboardPrimaryAction(StoryboardPrimaryActionKind.ADOPT_ALL, adoptableCount)
        generatableIds.isNotEmpty() -> StoryboardPrimaryAction(StoryboardPrimaryActionKind.GENERATE_ALL, generatableIds.size)
        allAdopted -> StoryboardPrimaryAction(StoryboardPrimaryActionKind.REPLAN_CHAPTER)
        else -> StoryboardPrimaryAction(StoryboardPrimaryActionKind.PLAN_CHAPTER)
    }

    val isStMode = state.lore.activeStDirectorId != null
    val activeStName = state.lore.stDirectorPresets
        .firstOrNull { it.id == state.lore.activeStDirectorId }?.name.orEmpty()
    val recipeState = IllustrationRecipeBarState(
        isStPresetMode = isStMode,
        modeLabel = if (isStMode) activeStName.ifBlank { state.lore.directorName } else "",
        styleName = activeStyleName,
        schemeName = scheme?.name.orEmpty(),
        characterCount = state.selections.size,
        hasSchemeWarning = scheme == null
    )

    val charPills = chapter?.characters.orEmpty().map { ch ->
        val look = ch.appearances.firstOrNull()
        StoryboardCharacterPill(
            key = ch.key,
            name = ch.name,
            appearanceZh = look?.natural.orEmpty(),
            tagsEn = look?.tags.orEmpty(),
            outfit = pillOutfitSummary(chapter, ch.key),
            locked = ch.appearanceLocked
        )
    }

    val liveSyncKey = Triple(
        activeChapterTask?.status,
        activeChapterTask?.generatedImages ?: 0,
        liveProgress?.completedImages ?: 0
    )
    LaunchedEffect(liveSyncKey) {
        if ((activeChapterTask != null || liveProgress != null) && !state.pickingChapter) {
            viewModel.reload()
        }
    }

    IllustrationStoryboardFeed(
        recipe = recipeState,
        characters = charPills,
        shots = uiShots,
        running = running,
        primaryAction = primaryAction,
        errorBanner = state.error,
        planning = state.pickingChapter,
        chapterLoading = state.chapter == null && state.error == null,
        liveHeader = if (activeChapterTask != null || liveProgress != null) {
            {
                CreateTabLiveTaskBanner(
                    task = activeChapterTask,
                    liveProgress = liveProgress,
                    onOpenQueue = { onOpenSection(IllustrationCenterSection.GALLERY) },
                    onCancelTask = onCancelAutomationTask
                )
            }
        } else null,
        onSelectPassages = { passagePickerOpen = true },
        onPlanChapter = triggerPlanChapter,
        onClearDrafts = {
            if (uiShots.isNotEmpty() || state.drafts.isNotEmpty() || state.sessions.isNotEmpty()) {
                clearConfirmOpen = true
            } else {
                viewModel.clearDrafts()
            }
        },
        onClickCharacter = { pill ->
            quickEditDraft = CharacterQuickEditDraft(
                characterKey = pill.key,
                name = pill.name,
                appearanceZh = pill.appearanceZh,
                tagsEn = pill.tagsEn,
                outfit = pill.outfit,
                locked = pill.locked
            )
        },
        onClickRecipeMode = { onOpenSection(IllustrationCenterSection.SETTINGS) },
        onClickRecipeStyle = { onOpenSection(IllustrationCenterSection.SETTINGS) },
        onClickRecipeScheme = { onOpenSection(IllustrationCenterSection.SETTINGS) },
        onOpenShotDetail = { activeShotId = it },
        onGenerateShot = { viewModel.approveAndGenerate(listOf(it)) },
        onRedrawShot = { viewModel.analyzeShot(it, true) },
        onAdoptShot = { shotId, versionId, idx -> viewModel.adopt(shotId, versionId, idx) },
        onSelectCandidate = { shotId, versionId, idx -> viewModel.selectCandidate(shotId, versionId, idx) },
        onRetryShot = { shotId ->
            val target = uiShots.firstOrNull { it.id == shotId }
            viewModel.analyzeShot(shotId, target?.status == ShotStatus.CANDIDATE || target?.status == ShotStatus.ADOPTED)
        },
        onSaveInlinePrompt = { shotId, editedPositive ->
            val target = uiShots.firstOrNull { it.id == shotId }
            if (target != null) {
                viewModel.editPrompt(
                    shotId,
                    editedPositive,
                    target.negative,
                    target.characterFields.map { it.second }
                )
            }
        },
        onDeleteShot = { shotId -> viewModel.deleteShot(shotId) },
        onPrimaryAction = {
            when (primaryAction.kind) {
                StoryboardPrimaryActionKind.PAUSE -> viewModel.pause()
                StoryboardPrimaryActionKind.ADOPT_ALL -> viewModel.adoptSelected()
                StoryboardPrimaryActionKind.GENERATE_ALL -> viewModel.approveAndGenerate(generatableIds)
                StoryboardPrimaryActionKind.PLAN_CHAPTER,
                StoryboardPrimaryActionKind.REPLAN_CHAPTER -> triggerPlanChapter()
            }
        }
    )

    quickEditDraft?.let { draft ->
        CharacterQuickEditSheet(
            draft = draft,
            onDismiss = { quickEditDraft = null },
            onSave = { updated ->
                quickEditDraft = null
                characterViewModel.saveQuickEdit(updated) { viewModel.reload() }
            }
        )
    }

    if (passagePickerOpen && chapter != null) {
        StudioPassagePickSheet(
            chapterIndex = center.chapterIndex,
            chapterBody = chapter.body,
            onDismiss = { passagePickerOpen = false },
            onConfirm = { picked ->
                passagePickerOpen = false
                val req = ReaderIllustrationRequest(
                    bookId = center.bookId,
                    chapterIndex = center.chapterIndex,
                    passages = picked.map { ReaderIllustrationPassage(it.id, it.startOffset, it.endOffset, it.text, it.stableAnchor) }
                )
                viewModel.accept(req)
                if (picked.size == 1) viewModel.directGenerateSingleDraft() else viewModel.splitDrafts()
            }
        )
    }

    if (clearConfirmOpen) {
        AlertDialog(
            onDismissRequest = { clearConfirmOpen = false },
            title = { Text(stringResource(R.string.v139_studio_clear_all_title)) },
            text = { Text(stringResource(R.string.v139_studio_clear_all_desc)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        clearConfirmOpen = false
                        activeShotId = null
                        viewModel.clearChapterSession()
                    },
                    modifier = Modifier.testTag("studio-clear-confirm")
                ) {
                    Text(
                        stringResource(R.string.v139_studio_clear_all_confirm),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { clearConfirmOpen = false }) {
                    Text(stringResource(R.string.v139_wheel_cancel))
                }
            }
        )
    }

    takeoverConfirmTaskId?.let { taskId ->
        AlertDialog(
            onDismissRequest = { takeoverConfirmTaskId = null },
            modifier = Modifier.testTag("studio-plan-takeover-dialog"),
            title = { Text(stringResource(R.string.v144_studio_plan_takeover_title)) },
            text = { Text(stringResource(R.string.v144_studio_plan_takeover_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        takeoverConfirmTaskId = null
                        onCancelAutomationTask?.invoke(taskId)
                        viewModel.pickChapterWithGlobalLimit()
                    },
                    modifier = Modifier.testTag("studio-plan-takeover-confirm")
                ) { Text(stringResource(R.string.v144_studio_plan_takeover_confirm), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { takeoverConfirmTaskId = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    CenterShotDialogs(
        state, uiShots, viewModel, confirmation, { confirmation = null },
        editingShotId, { editingShotId = null }, reconcilingShotId, { reconcilingShotId = null }
    )
}

/** Kept for backward compatibility with existing V134/V135 preview tests. */
@Composable
internal fun CenterStageRail(stage: Int, hasSession: Boolean, hasSplit: Boolean, onSelect: (Int) -> Unit) {
    val labels = listOf(
        R.string.iv2_stage_select, R.string.iv2_stage_split, R.string.iv2_stage_review,
        R.string.iv2_stage_generate, R.string.iv2_stage_adopt
    )
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.Top) {
        labels.forEachIndexed { index, label ->
            val enabled = index == 0 || (index == 1 && (hasSplit || hasSession)) || (index >= 2 && hasSession)
            val active = index == stage
            val done = enabled && index < stage
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = enabled) { onSelect(index) }
                    .padding(vertical = 2.dp)
                    .testTag("center-stage-$index"),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier.size(24.dp).clip(RoundedCornerShape(50)).background(
                        when {
                            active -> MaterialTheme.colorScheme.primary
                            done -> MaterialTheme.colorScheme.secondaryContainer
                            else -> MaterialTheme.colorScheme.surfaceContainerHigh
                        }
                    ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (done) "✓" else "${index + 1}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    stringResource(label),
                    modifier = Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun pillOutfitSummary(
    chapter: com.mozhi.reader.core.illustrationv2.host.HostChapterContext?,
    characterKey: String
): String {
    if (chapter == null) return ""
    val outfitId = chapter.outfits.firstOrNull { it.name.contains(characterKey, ignoreCase = true) }?.detail
    return outfitId.orEmpty()
}
