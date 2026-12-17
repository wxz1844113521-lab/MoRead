package com.mozhi.reader.feature.illustrationv2.center

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.SessionStatus
import com.mozhi.reader.ai.illustrationv2.ShotStatus as SessionShotStatus
import com.mozhi.reader.feature.illustrationv2.FoldSection
import com.mozhi.reader.feature.illustrationv2.IllustrationNotice
import com.mozhi.reader.feature.illustrationv2.ShotStatus
import com.mozhi.reader.feature.illustrationv2.SplitProposalUi
import com.mozhi.reader.feature.illustrationv2.controlOptionLabel
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmCoordinator
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmGate
import com.mozhi.reader.feature.illustrationv2.host.IllustrationHostState
import com.mozhi.reader.feature.illustrationv2.host.NovelAiIllustrationViewModel
import com.mozhi.reader.feature.illustrationv2.host.availableGenerateConfirmLore
import com.mozhi.reader.feature.illustrationv2.host.buildGenerateConfirmContext
import com.mozhi.reader.feature.illustrationv2.host.buildGenerateConfirmTargets
import com.mozhi.reader.feature.illustrationv2.host.createGenerateConfirmCoordinator
import com.mozhi.reader.feature.illustrationv2.host.needsSnapshotUpdate
import com.mozhi.reader.feature.illustrationv2.host.toIllustrationUi
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryViewModel

internal data class CenterConfirmation(
    val message: Int,
    val unknown: Boolean = false,
    val generation: CenterGenerationPlan? = null,
    val action: () -> Unit
)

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
    onDetailOpenChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val session = state.session
    val changed = state.needsSnapshotUpdate()
    var selectedVersions by remember { mutableStateOf(emptyMap<String, String>()) }
    val uiShots = session?.shots?.sortedBy { it.order }?.map { shot ->
        val passage = session.input.passages.firstOrNull { it.id in shot.passageIds }
        shot.toIllustrationUi(session, selectedVersions[shot.id], state.liveInput.takeUnless { changed }, state.busy,
            context.getString(R.string.iv2_host_shot_number, shot.order + 1),
            context.getString(R.string.iv2_host_anchor, passage?.startOffset ?: 0, passage?.endOffset ?: 0),
            candidateLabel = { number -> context.getString(R.string.iv2_candidate_label, number) }).let {
            val notices = if (shot.status == SessionShotStatus.PAUSED) {
                it.notices.map { notice -> notice.copy(blocking = false) }
            } else it.notices
            it.copy(notices = notices + listOfNotNull(state.error?.let { error -> IllustrationNotice(error) }))
        }
    }.orEmpty()
    val running = session?.status == SessionStatus.RUNNING
    val hasCandidates = uiShots.any { it.status == ShotStatus.CANDIDATE || it.status == ShotStatus.ADOPTED }
    val hasPendingReview = uiShots.any { it.status in setOf(ShotStatus.NOT_STARTED, ShotStatus.ANALYZING, ShotStatus.NEEDS_REVIEW) }
    val hasApproved = uiShots.any { it.status == ShotStatus.REVIEWED }
    val derivedStage = when {
        session == null -> if (state.splitProposals.isNotEmpty()) 1 else 0
        running || uiShots.any { it.status == ShotStatus.GENERATING } -> 3
        hasPendingReview -> 2
        hasApproved && !hasCandidates -> 3
        hasCandidates -> 4
        else -> 2
    }
    var quickEditFocus by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(focusSelectionKey) {
        if (!focusSelectionKey.isNullOrBlank()) {
            quickEditFocus = focusSelectionKey
            onFocusSelectionConsumed()
        }
    }
    var stageOverride by remember(session?.id) { mutableStateOf<Int?>(null) }
    // 等会话加载完成后再落到选段步骤，避免 remember(session?.id) 在会话晚到时把步骤重置回“采用”。
    LaunchedEffect(quickEditFocus, session?.id) {
        if (!quickEditFocus.isNullOrBlank() && session != null) {
            stageOverride = 0
            quickEditFocus = null
        }
    }
    val stage = stageOverride ?: derivedStage
    var activeShotId by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(activeShotId != null) { onDetailOpenChange(activeShotId != null) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { onDetailOpenChange(false) }
    }
    var confirmation by remember(session?.id) { mutableStateOf<CenterConfirmation?>(null) }
    var generateConfirm by remember(session?.id) { mutableStateOf<GenerateConfirmCoordinator?>(null) }
    val generation = centerGenerationPlan(session, uiShots, state.candidateCount)
    fun confirmGeneration(plan: CenterGenerationPlan?, refill: Boolean = false) {
        val currentSession = session ?: return
        if (plan == null || plan.total == 0) return
        val finish = { if (refill) stageOverride = 3 }
        val targets = buildGenerateConfirmTargets(currentSession, uiShots.associate { it.id to it.title }, plan.ids)
        if (targets.isEmpty()) { finish(); viewModel.generate(plan.ids); return }
        GenerateConfirmGate.dispatch(state.skipGenerateConfirm, openDialog = {
            generateConfirm = viewModel.createGenerateConfirmCoordinator(currentSession.id, targets,
                buildGenerateConfirmContext(currentSession), state.lore.directorPresets,
                availableGenerateConfirmLore(state, center.bookId), plan.total, finish)
        }, generateDirectly = { finish(); viewModel.generate(plan.ids) })
    }
    var editingShotId by remember { mutableStateOf<String?>(null) }
    var reconcilingShotId by remember { mutableStateOf<String?>(null) }
    var showCast by remember { mutableStateOf(false) }
    var selectedShotIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    if (!center.hasBook) {
        CenterNeedBook(onOpenSection)
        return
    }
    var autoSelected by remember(session?.id) { mutableStateOf(false) }
    LaunchedEffect(stage, session?.id, state.busy) {
        if (stage == 3 && !state.busy && !autoSelected) {
            selectedShotIds = uiShots.filter { it.canGenerate }.map { it.id }.toSet(); autoSelected = true
        }
    }
    val chapter = state.chapter
    val scheme = chapter?.schemes?.firstOrNull { it.id == state.schemeId }
    val blockers = emptyList<String>()
    val canAnalyze = !state.busy && state.drafts.isNotEmpty() && scheme != null && state.splitProposals.isEmpty()
    val castSummary = state.selections.mapNotNull { selected ->
        chapter?.characters?.firstOrNull { it.key == selected.characterKey }?.name
    }.joinToString(" · ").ifBlank { stringResource(R.string.iv2_host_no_cast) }
    val splitUi = state.splitProposals.mapIndexed { index, proposal ->
        SplitProposalUi(
            id = "split-$index-${proposal.passageIds.joinToString("-")}",
            passageIds = proposal.passageIds,
            passagePreview = proposal.passageIds.mapNotNull { id -> state.drafts.firstOrNull { it.id == id }?.text }
                .joinToString(" … ").take(160),
            summary = proposal.summary,
            suggestedFraming = proposal.suggestedFraming,
            characterNames = proposal.characterKeys.mapNotNull { key ->
                session?.input?.characterSnapshot?.firstOrNull { it.key == key }?.name
                    ?: chapter?.characters?.firstOrNull { it.key == key }?.name
            }.joinToString(" · ")
        )
    }
    val topNotices = (state.warnings + chapter?.notices.orEmpty()).distinct()
    val visibleNotices = topNotices
    val activeLoreCount = state.lore.entries.count {
        it.enabled && (it.scope == LoreScope.GLOBAL || it.bookId == center.bookId)
    }
    val loreSummary = stringResource(
        R.string.iv2_center_summary_lore_value,
        activeLoreCount,
        state.lore.directorName.ifBlank { stringResource(R.string.director_preset_none) }
    )
    if (chapterDialog) ChapterPlanDialog(state, limit = chapterPlanLimit, onLimitChange = onChapterPlanLimit,
        prepare = chapterPlanPrepare, onPrepareChange = onChapterPlanPrepare,
        onDismiss = { onChapterDialog(false) },
        onStart = { limit, prepare ->
            activeShotId = null
            stageOverride = 0
            onChapterDialog(false)
            viewModel.pickChapter(limit, prepare)
        })
    LaunchedEffect(state.splitInput) {
        if (state.splitInput != null) stageOverride = 1
    }

    activeShotId?.let { id ->
        val shot = uiShots.firstOrNull { it.id == id }
        if (shot == null) {
            activeShotId = null
        } else {
            BackHandler { activeShotId = null }
            IllustrationCenterShotDetail(
                shot = shot, busy = state.busy,
                onBack = { activeShotId = null },
                onSelectVersion = { versionId -> selectedVersions = selectedVersions + (id to versionId) },
                onCandidateSelected = { versionId, index -> viewModel.selectCandidate(id, versionId, index) },
                onAnalyze = { viewModel.analyzeShot(id) },
                onRedraw = { viewModel.analyzeShot(id, true) },
                onApprove = { viewModel.approve(id) },
                onEditPrompt = { editingShotId = id },
                onGenerate = { generation?.selected(setOf(id))?.let { confirmGeneration(it) } },
                onAdopt = { versionId, candidateIndex -> viewModel.adopt(id, versionId, candidateIndex) },
                onRetryUnknown = { viewModel.retryUnknownAsNewVersion(id) },
                onResolvePending = { reconcilingShotId = id; viewModel.inspectPending(id) }
            )
            CenterShotDialogs(state, uiShots, viewModel, confirmation, { confirmation = null },
                editingShotId, { editingShotId = null }, reconcilingShotId, { reconcilingShotId = null })
            GenerateConfirmDialogHost(generateConfirm, state.skipGenerateConfirm,
                viewModel::setSkipGenerateConfirm) { generateConfirm = null }
            return
        }
    }

    Column(Modifier.fillMaxSize()) {
        CenterStageRail(stage, session != null, state.splitProposals.isNotEmpty()) { target ->
            stageOverride = target
            activeShotId = null
        }
        if (stage >= 2 && generation?.refill == true) {
            OutlinedButton(onClick = { confirmGeneration(generation, refill = true) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("center-refill")) {
                Text(stringResource(R.string.iv2_refill_all, generation.ids.size, generation.total))
            }
        }
        Box(Modifier.weight(1f)) {
            when (stage) {
                0 -> DraftStage(state, splitUi, castSummary, scheme?.let { "${it.name} · ${it.model}" }.orEmpty(),
                    loreSummary,
                    state.error, visibleNotices,
                    blockers, canAnalyze,
                    onChapter = { onChapterDialog(true) }, onEdit = viewModel::instruction,
                    onRemove = viewModel::removeDraft, onMoveUp = viewModel::moveDraftUp,
                    onOpenCast = { showCast = true }, onOpenSection = onOpenSection,
                    onSelectSession = { viewModel.selectSession(it); stageOverride = null },
                    onDeleteSession = viewModel::deleteSession,
                    onAnalyze = { viewModel.splitDrafts(); stageOverride = 1 },
                    onGoSplit = { stageOverride = 1 })
                1 -> SplitStage(splitUi, state.busy, state.error, existingShotCount = uiShots.size,
                    onMoveUp = viewModel::splitMoveUp, onMerge = viewModel::splitMergePrevious,
                    onRemove = viewModel::splitRemove,
                    onConfirm = { viewModel.confirmSplit(); stageOverride = 2 },
                    onDiscard = { viewModel.discardSplit(); stageOverride = 0 },
                    onBack = { stageOverride = 0 })
                2 -> ReviewStage(uiShots, state, changed, running,
            onOpen = { activeShotId = it }, onApprove = { viewModel.approve(it); stageOverride = null },
                    onAnalyze = { viewModel.analyzeShot(it) },
                    onApproveAll = { viewModel.approveAll(); stageOverride = null },
                    onUpdateSnapshot = { confirmation = CenterConfirmation(R.string.iv2_host_update_note) { viewModel.updateSnapshot() } },
                    onNext = { stageOverride = 3 })
                3 -> GenerateStage(uiShots, state, running, selectedShotIds,
                    onToggle = { id -> selectedShotIds = if (id in selectedShotIds) selectedShotIds - id else selectedShotIds + id },
                    onCount = viewModel::setCandidateCount,
                    onGenerate = { ids -> generation?.selected(ids.toSet())?.let { confirmGeneration(it) } },
                    onPause = viewModel::pause,
                    onUpdateSnapshot = { confirmation = CenterConfirmation(R.string.iv2_host_update_note) { viewModel.updateSnapshot() } },
                    onNext = { stageOverride = 4 },
                    onGoReview = { stageOverride = 2 })
                else -> AdoptStage(uiShots, state,
                    onOpen = { activeShotId = it },
                    onCandidate = { shotId, versionId, index -> viewModel.selectCandidate(shotId, versionId, index) },
                    onAdoptSelected = { confirmation = CenterConfirmation(R.string.iv2_host_adopt_selected_confirm) { viewModel.adoptSelected() } })
            }
        }
    }
    if (showCast) {
        CastDialog(chapter, state.selections,
            onToggle = viewModel::chooseCharacter,
            onAppearance = viewModel::appearance, onOutfit = viewModel::outfit,
            onDismiss = { showCast = false })
    }
    CenterShotDialogs(state, uiShots, viewModel, confirmation, { confirmation = null },
        editingShotId, { editingShotId = null }, reconcilingShotId, { reconcilingShotId = null })
    GenerateConfirmDialogHost(generateConfirm, state.skipGenerateConfirm,
        viewModel::setSkipGenerateConfirm) { generateConfirm = null }
}

@Composable
internal fun CenterStageRail(stage: Int, hasSession: Boolean, hasSplit: Boolean, onSelect: (Int) -> Unit) {
    val labels = listOf(R.string.iv2_stage_select, R.string.iv2_stage_split, R.string.iv2_stage_review,
        R.string.iv2_stage_generate, R.string.iv2_stage_adopt)
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.Top) {
        labels.forEachIndexed { index, label ->
            val enabled = index == 0 || (index == 1 && (hasSplit || hasSession)) || (index >= 2 && hasSession)
            val active = index == stage
            val done = enabled && index < stage
            val circleColor = when {
                active -> MaterialTheme.colorScheme.primary
                done -> MaterialTheme.colorScheme.secondaryContainer
                else -> MaterialTheme.colorScheme.surfaceContainerHigh
            }
            val contentColor = when {
                active -> MaterialTheme.colorScheme.onPrimary
                done -> MaterialTheme.colorScheme.onSecondaryContainer
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            val lineColor = if (done) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.outlineVariant
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = enabled) { onSelect(index) }
                    .padding(vertical = 2.dp)
                    .testTag("center-stage-$index"),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).height(1.dp).background(
                        if (index == 0) androidx.compose.ui.graphics.Color.Transparent else lineColor))
                    Box(Modifier.size(24.dp).clip(RoundedCornerShape(50)).background(circleColor),
                        contentAlignment = Alignment.Center) {
                        Text(
                            if (done) "✓" else "${index + 1}",
                            style = MaterialTheme.typography.labelSmall,
                            color = contentColor,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Box(Modifier.weight(1f).height(1.dp).background(
                        if (index == labels.lastIndex) androidx.compose.ui.graphics.Color.Transparent else lineColor))
                }
                Text(
                    stringResource(label),
                    modifier = Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DraftStage(
    state: IllustrationHostState,
    splitUi: List<SplitProposalUi>,
    castSummary: String,
    schemeSummary: String,
    loreSummary: String,
    error: String?,
    notices: List<String>,
    blockers: List<String>,
    canAnalyze: Boolean,
    onChapter: () -> Unit,
    onEdit: (String) -> Unit,
    onRemove: (String) -> Unit,
    onMoveUp: (String) -> Unit,
    onOpenCast: () -> Unit,
    onOpenSection: (IllustrationCenterSection) -> Unit,
    onSelectSession: (String) -> Unit,
    onDeleteSession: (String) -> Unit,
    onAnalyze: () -> Unit,
    onGoSplit: () -> Unit
) {
    var pendingDeleteSession by remember { mutableStateOf<GenerationSession?>(null) }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.iv2_center_drafts_title),
                                style = MaterialTheme.typography.titleMedium)
                            if (state.drafts.isNotEmpty()) Text(" ${state.drafts.size}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.tertiary)
                        }
                        Text(stringResource(R.string.generate_confirm_chapter_plan_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FilledTonalButton(onClick = onChapter, enabled = !state.busy,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.heightIn(min = 36.dp).testTag("chapter-plan")) {
                        Text(stringResource(if (state.pickingChapter) R.string.chapter_plan_progress
                            else R.string.chapter_plan_title), style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (state.pickingChapter) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (state.drafts.isEmpty()) item {
                Text(stringResource(R.string.iv2_center_drafts_empty), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            itemsIndexed(state.drafts, key = { _, passage -> passage.id }) { index, passage ->
                Surface(shape = RoundedCornerShape(14.dp), tonalElevation = 1.dp) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.iv2_host_shot_number, index + 1),
                                style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            TextButton(enabled = index > 0 && !state.busy, onClick = { onMoveUp(passage.id) }) {
                                Text(stringResource(R.string.iv2_host_reorder_up))
                            }
                            TextButton(enabled = !state.busy, onClick = { onRemove(passage.id) }) {
                                Text(stringResource(R.string.iv2_host_remove_draft))
                            }
                        }
                        Text(passage.text, style = MaterialTheme.typography.bodyMedium, maxLines = 3,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            item {
                OutlinedTextField(value = state.instruction, onValueChange = onEdit,
                    label = { Text(stringResource(R.string.iv2_instruction)) }, enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth().testTag("center-instruction"), minLines = 2)
            }
            item {
                Surface(shape = RoundedCornerShape(14.dp), tonalElevation = 1.dp) {
                    Column(Modifier.fillMaxWidth().padding(4.dp)) {
                        CenterSummaryRow(stringResource(R.string.iv2_center_summary_scheme),
                            schemeSummary.ifBlank { stringResource(R.string.iv2_not_configured) }) {
                            onOpenSection(IllustrationCenterSection.SETTINGS)
                        }
                        CenterSummaryRow(stringResource(R.string.iv2_center_summary_lore), loreSummary) {
                            onOpenSection(IllustrationCenterSection.LORE)
                        }
                        CenterSummaryRow(stringResource(R.string.iv2_center_summary_characters), castSummary) { onOpenCast() }
                    }
                }
            }
            if (error != null || blockers.isNotEmpty() || notices.isNotEmpty()) {
                item {
                    DraftWarnings(error, blockers, notices)
                }
            }
            if (state.pendingSuggestions > 0) item {
                Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(12.dp)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.iv2_pending_suggestions_banner, state.pendingSuggestions),
                            Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton({ onOpenSection(IllustrationCenterSection.CHARACTERS) }) {
                            Text(stringResource(R.string.iv2_pending_suggestions_action))
                        }
                    }
                }
            }
            if (splitUi.isNotEmpty()) item {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(12.dp)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.iv2_split_title), Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = onGoSplit) { Text(stringResource(R.string.iv2_split_confirm)) }
                    }
                }
            }
            if (state.sessions.isNotEmpty()) item {
                FoldSection(
                    title = stringResource(R.string.iv2_center_sessions_title),
                    summary = "${state.sessions.size} 个会话 · 点开切换或删除",
                    count = state.sessions.size,
                    initiallyExpanded = state.sessions.size <= 2,
                    testTag = "center-sessions-section"
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        state.sessions.forEachIndexed { index, saved ->
                            val current = state.session?.id == saved.id
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Surface(onClick = { onSelectSession(saved.id) }, enabled = !state.busy,
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (current) MaterialTheme.colorScheme.secondaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, if (current)
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                                    modifier = Modifier.weight(1f).testTag("center-session-$index")) {
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Text(stringResource(R.string.iv2_center_session_open, index + 1, saved.shots.size),
                                            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                                            modifier = Modifier.weight(1f))
                                        if (current) {
                                            Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.primary) {
                                                Text("使用中", style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                            }
                                        } else Text("›", style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                TextButton(enabled = !state.busy && saved.status != SessionStatus.RUNNING,
                                    onClick = { pendingDeleteSession = saved },
                                    contentPadding = PaddingValues(horizontal = 6.dp),
                                    modifier = Modifier.testTag("center-session-delete-$index")) {
                                    Text("删除", style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
        CenterBottomBar {
            if (splitUi.isNotEmpty()) {
                Button(onClick = onGoSplit, enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("center-go-split")) {
                    Text(stringResource(R.string.iv2_split_title))
                }
            } else {
                Button(onClick = onAnalyze, enabled = canAnalyze,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("iv2-analyze")) {
                    Text(stringResource(R.string.iv2_analyze))
                }
            }
        }
    }
    pendingDeleteSession?.let { saved ->
        AlertDialog(onDismissRequest = { pendingDeleteSession = null },
            title = { Text("删除这个历史会话？") },
            text = { Text("仅删除会话记录；已生成的插图、已采用到正文的配图与图库内容不受影响，且无法恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteSession(saved.id); pendingDeleteSession = null
                }, modifier = Modifier.testTag("center-session-delete-confirm")) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteSession = null }) { Text("取消") }
            })
    }
}

@Composable
private fun SplitStage(
    proposals: List<SplitProposalUi>,
    busy: Boolean,
    error: String? = null,
    existingShotCount: Int = 0,
    onMoveUp: (Int) -> Unit,
    onMerge: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onConfirm: () -> Unit,
    onDiscard: () -> Unit,
    onBack: () -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (proposals.isNotEmpty()) item {
                Text(stringResource(R.string.iv2_split_hint), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (error != null) item { CenterBanner(error, error = true) }
            if (proposals.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(top = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (existingShotCount > 0) "当前没有待确认的拆分" else "还没有分镜提案",
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        if (existingShotCount > 0) "当前会话已有 $existingShotCount 个镜头，可在「审核」查看；如需重新拆分，请回到「选段」重新选择正文。"
                        else "回到「选段」选择正文后，点击底部按钮生成分镜提案。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    OutlinedButton(onClick = onBack, enabled = !busy,
                        modifier = Modifier.testTag("iv2-split-empty-back")) { Text(stringResource(R.string.iv2_center_step_prev)) }
                }
            }
            itemsIndexed(proposals, key = { _, item -> item.id }) { index, proposal ->
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth().testTag("iv2-split-$index")) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.iv2_split_proposal_item, index + 1),
                                style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            if (proposal.suggestedFraming.isNotBlank()) {
                                Text(controlOptionLabel("framing", proposal.suggestedFraming),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.tertiary)
                            }
                        }
                        if (proposal.summary.isNotBlank()) Text(proposal.summary,
                            style = MaterialTheme.typography.bodyMedium)
                        Text(proposal.passagePreview, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (proposal.characterNames.isNotBlank()) Text(proposal.characterNames,
                            style = MaterialTheme.typography.labelSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(enabled = index > 0 && !busy, onClick = { onMoveUp(index) }) {
                                Text(stringResource(R.string.iv2_split_move_up))
                            }
                            TextButton(enabled = index > 0 && !busy, onClick = { onMerge(index) }) {
                                Text(stringResource(R.string.iv2_split_merge_prev))
                            }
                            TextButton(enabled = !busy, onClick = { onRemove(index) }) {
                                Text(stringResource(R.string.iv2_split_remove))
                            }
                        }
                    }
                }
            }
        }
        if (proposals.isNotEmpty()) {
            CenterBottomBar {
                Button(onClick = onConfirm, enabled = proposals.isNotEmpty() && !busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("iv2-confirm-split")) {
                    Text(stringResource(R.string.iv2_split_confirm))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onBack, enabled = !busy) { Text(stringResource(R.string.iv2_center_step_prev)) }
                    TextButton(onClick = onDiscard, enabled = !busy) { Text(stringResource(R.string.iv2_split_discard)) }
                }
            }
        }
    }
}
