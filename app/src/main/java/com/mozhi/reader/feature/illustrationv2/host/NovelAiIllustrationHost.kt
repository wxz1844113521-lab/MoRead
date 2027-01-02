package com.mozhi.reader.feature.illustrationv2.host

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import com.mozhi.reader.R
import com.mozhi.reader.ai.illustrationv2.SessionStatus
import com.mozhi.reader.ai.illustrationv2.ShotStatus as SessionShotStatus
import com.mozhi.reader.feature.illustrationv2.*
import com.mozhi.reader.feature.reader.ReaderIllustrationRequest
import com.mozhi.reader.ui.components.MoReadSecondaryPage
import com.mozhi.reader.ui.components.MoReadSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class HostPage { READER, STORYBOARD, SHOT, CHARACTERS, SETTINGS }
private data class HostConfirmation(val message: Int, val unknown: Boolean = false, val action: () -> Unit)

@Composable
fun NovelAiIllustrationHost(
    bookId: Long,
    chapterIndex: Int,
    onBack: () -> Unit,
    onOpenImageSettings: () -> Unit,
    onOpenCharacterLibrary: () -> Unit,
    incomingSelection: ReaderIllustrationRequest? = null,
    onSelectionConsumed: (ReaderIllustrationRequest) -> Unit = {},
    viewModel: NovelAiIllustrationViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var page by remember { mutableStateOf(HostPage.READER) }
    var activeShotId by remember { mutableStateOf<String?>(null) }
    var selectedVersions by remember { mutableStateOf(emptyMap<String, String>()) }
    var confirmation by remember { mutableStateOf<HostConfirmation?>(null) }
    var advanced by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    var reconciling by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    BackHandler(page != HostPage.READER) { page = HostPage.READER }
    LaunchedEffect(bookId, chapterIndex) { viewModel.open(bookId, chapterIndex) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.reload(); viewModel.checkAutoAnalysis() }
    LaunchedEffect(incomingSelection) {
        incomingSelection?.let { viewModel.accept(it); onSelectionConsumed(it) }
    }
    val scheme = state.chapter?.schemes?.firstOrNull { it.id == state.schemeId }
    val settings = GenerationSettingsSummary(scheme = scheme?.name.orEmpty(), model = scheme?.model.orEmpty(),
        dimensions = scheme?.dimensions.orEmpty(), configured = scheme != null, advancedExpanded = advanced,
        candidatesPerShot = state.candidateCount,
        advanced = scheme?.let { listOf(stringResource(R.string.iv2_host_steps) to it.steps.toString(),
            stringResource(R.string.iv2_host_sampler) to it.sampler,
            stringResource(R.string.iv2_host_scale) to it.scale.toString()) }.orEmpty())
    val rules = IllustrationRulesSummary(
        state.lore.entries.joinToString(" · ").take(60).ifBlank { stringResource(R.string.iv2_rules_missing) },
        warnings = state.lore.warning?.let { listOf(IllustrationNotice(it)) } ?: emptyList())
    val notices = listOfNotNull(state.error?.let { IllustrationNotice(it) }, state.adoptMessage?.let { IllustrationNotice(it, false) }) +
        (state.warnings + state.chapter?.notices.orEmpty()).distinct().map { IllustrationNotice(it, false) }
    val cast = state.selections.mapNotNull { selected -> state.chapter?.characters?.firstOrNull { it.key == selected.characterKey }?.name }
        .joinToString(" · ").ifBlank { stringResource(R.string.iv2_host_no_cast) }
    val session = state.session
    val changed = state.needsSnapshotUpdate()
    val uiShots = session?.shots?.sortedBy { it.order }?.map { shot ->
        val passage = session.input.passages.firstOrNull { it.id in shot.passageIds }
        shot.toIllustrationUi(session, selectedVersions[shot.id], state.liveInput, state.busy,
            stringResource(R.string.iv2_host_shot_number, shot.order + 1),
            stringResource(R.string.iv2_host_anchor, passage?.startOffset ?: 0, passage?.endOffset ?: 0),
            candidateLabel = { number -> context.getString(R.string.iv2_candidate_label, number) },
            forceStale = changed).let {
                it.copy(notices = it.notices + listOfNotNull(state.error?.let { error -> IllustrationNotice(error) }))
            }
    }.orEmpty()
    val draftById = state.drafts.associateBy { it.id }
    val splitUi = state.splitProposals.mapIndexed { index, proposal ->
        SplitProposalUi(
            id = "split-$index-${proposal.passageIds.joinToString("-")}",
            passageIds = proposal.passageIds,
            passagePreview = proposal.passageIds.mapNotNull { draftById[it]?.text }.joinToString(" … ").take(160),
            summary = proposal.summary,
            suggestedFraming = proposal.suggestedFraming,
            characterNames = proposal.characterKeys.mapNotNull { key -> session?.input?.characterSnapshot?.firstOrNull { it.key == key }?.name
                ?: state.chapter?.characters?.firstOrNull { it.key == key }?.name }.joinToString(" · ")
        )
    }
    val actions = object : IllustrationActions {
        override fun onManageCharacterLibrary() = onOpenCharacterLibrary()
        override fun onOpenCharacterInbox() = onOpenCharacterLibrary()
        override fun onBack() { if (page == HostPage.READER) onBack() else page = HostPage.READER }
        override fun onOpenStoryboard() { page = HostPage.STORYBOARD }
        override fun onOpenCharacters() { page = HostPage.CHARACTERS }
        override fun onOpenSettings() { page = HostPage.SETTINGS }
        override fun onOpenRules() { page = HostPage.SETTINGS }
        override fun onInstructionChange(value: String) = viewModel.instruction(value)
        override fun onAnalyze() = viewModel.splitDrafts()
        override fun onSplitRemove(index: Int) = viewModel.splitRemove(index)
        override fun onSplitMoveUp(index: Int) = viewModel.splitMoveUp(index)
        override fun onSplitMergePrevious(index: Int) = viewModel.splitMergePrevious(index)
        override fun onConfirmSplit() = viewModel.confirmSplit()
        override fun onDiscardSplit() = viewModel.discardSplit()
        override fun onAnalyzeShot(shotId: String) = viewModel.analyzeShot(shotId)
        override fun onRedraw(shotId: String) { selectedVersions = selectedVersions - shotId; viewModel.analyzeShot(shotId, true) }
        override fun onEditPrompt(shotId: String) { editing = shotId }
        override fun onOpenShot(shotId: String) { page = HostPage.SHOT; activeShotId = shotId }
        override fun onSelectVersion(shotId: String, versionId: String) { selectedVersions = selectedVersions + (shotId to versionId) }
        override fun onReview(shotId: String) = viewModel.approve(shotId)
        override fun onApproveAll() = viewModel.approveAll()
        override fun onGenerate(shotId: String) = viewModel.generate(listOf(shotId))
        override fun onAdopt(shotId: String, versionId: String) = viewModel.adopt(shotId, versionId)
        override fun onCandidateSelected(shotId: String, versionId: String, index: Int) = viewModel.selectCandidate(shotId, versionId, index)
        override fun onAdoptSelected() {
            val count = uiShots.count { it.hasSelectedAdoptableCandidate }
            if (count > 0) confirmation = HostConfirmation(R.string.iv2_host_adopt_selected_confirm) { viewModel.adoptSelected() }
        }
        override fun onCandidateCountChange(count: Int) = viewModel.setCandidateCount(count)
        override fun onPause() = viewModel.pause()
        override fun onResumeNotStarted() {
            val ids = uiShots.filter { it.canGenerate }.map { it.id }
            viewModel.generate(ids)
        }
        override fun onRetryUnknown(shotId: String) = viewModel.retryUnknownAsNewVersion(shotId)
        override fun onResolvePendingAdoption(shotId: String) { reconciling = shotId; viewModel.inspectPending(shotId) }
        override fun onCharacterSelected(characterId: String, selected: Boolean) = viewModel.chooseCharacter(characterId, selected)
        override fun onAppearanceSelected(characterId: String, appearanceId: String) = viewModel.appearance(characterId, appearanceId)
        override fun onOutfitSelected(characterId: String, outfitId: String) = viewModel.outfit(characterId, outfitId)
        override fun onAdvancedExpanded(expanded: Boolean) { advanced = expanded }
    }
    when (page) {
        HostPage.READER -> MoReadSecondaryPage(title = stringResource(R.string.iv2_host_title),
            subtitle = state.chapter?.chapterTitle.orEmpty(), onBack = onBack) {
            item { IllustrationReaderPanel(IllustrationReaderState(state.drafts.map { it.text }, cast,
                state.instruction, rules, settings, notices, state.busy, state.drafts.isNotEmpty(),
                splitUi, state.pendingSuggestions, state.analysisPaused), actions, scrollable = false) }
            if (splitUi.isNotEmpty()) item {
                MoReadSection(title = stringResource(R.string.iv2_split_title),
                    footer = stringResource(R.string.iv2_split_hint)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        splitUi.forEachIndexed { index, proposal ->
                            Column(Modifier.fillMaxWidth().testTag("iv2-split-$index"),
                                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(stringResource(R.string.iv2_split_proposal_item, index + 1),
                                    style = MaterialTheme.typography.titleSmall)
                                if (proposal.summary.isNotBlank()) Text(proposal.summary, style = MaterialTheme.typography.bodyMedium)
                                Text(proposal.passagePreview, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (proposal.characterNames.isNotBlank()) Text(proposal.characterNames,
                                    style = MaterialTheme.typography.labelSmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(enabled = index > 0 && !state.busy, onClick = { actions.onSplitMoveUp(index) }) {
                                        Text(stringResource(R.string.iv2_split_move_up))
                                    }
                                    TextButton(enabled = index > 0 && !state.busy, onClick = { actions.onSplitMergePrevious(index) }) {
                                        Text(stringResource(R.string.iv2_split_merge_prev))
                                    }
                                    TextButton(enabled = !state.busy, onClick = { actions.onSplitRemove(index) }) {
                                        Text(stringResource(R.string.iv2_split_remove))
                                    }
                                }
                            }
                        }
                        Button(onClick = actions::onConfirmSplit, enabled = splitUi.isNotEmpty() && !state.busy,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("iv2-confirm-split")) {
                            Text(stringResource(R.string.iv2_split_confirm))
                        }
                        TextButton(onClick = actions::onDiscardSplit, enabled = !state.busy,
                            modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.iv2_split_discard)) }
                    }
                }
            }
            item {
                MoReadSection(title = stringResource(R.string.iv2_host_shot_list)) {
                    state.drafts.forEachIndexed { index, passage -> Row(Modifier.padding(8.dp)) {
                        Text(stringResource(R.string.iv2_host_shot_number, index + 1), Modifier.weight(1f))
                        TextButton({ viewModel.moveDraftUp(passage.id) }, enabled = !state.busy && index > 0) { Text(stringResource(R.string.iv2_host_reorder_up)) }
                        TextButton({ viewModel.removeDraft(passage.id) }, enabled = !state.busy) { Text(stringResource(R.string.iv2_host_remove_draft)) }
                    } }
                }
            }
            if (state.sessions.isNotEmpty()) item {
                MoReadSection(title = stringResource(R.string.iv2_host_sessions)) {
                    state.sessions.forEachIndexed { index, saved -> TextButton({ viewModel.selectSession(saved.id); page = HostPage.STORYBOARD }, enabled = !state.busy) {
                        Text(stringResource(R.string.iv2_host_session, index + 1, saved.shots.size))
                    } }
                }
            }
        }
        HostPage.STORYBOARD -> IllustrationStoryboardPage(IllustrationStoryboardState(
            state.chapter?.chapterTitle.orEmpty(), uiShots, cast, settings, rules, notices,
            session?.status == SessionStatus.RUNNING, session?.status == SessionStatus.RUNNING,
            !state.busy && session?.shots?.any { it.status in setOf(SessionShotStatus.APPROVED, SessionShotStatus.PAUSED) } == true,
            state.candidateCount, state.pendingSuggestions, state.analysisPaused, state.adopting), actions)
        HostPage.SHOT -> uiShots.firstOrNull { it.id == activeShotId }?.let { IllustrationShotPage(it, actions) }
            ?: MoReadSecondaryPage(title = stringResource(R.string.iv2_host_title), onBack = actions::onBack) {
                item { Text(stringResource(R.string.iv2_host_restore_error)) }
            }
        HostPage.CHARACTERS -> IllustrationCharactersPage(IllustrationCharactersState(
            state.chapter?.chapterTitle.orEmpty(), state.chapter?.characters?.map { character ->
                val selection = state.selections.firstOrNull { it.characterKey == character.key }
                IllustrationCharacterUi(character.key, character.name, selection != null,
                    character.appearances.map { CharacterAppearanceUi(it.id, it.name, it.natural.ifBlank { it.tags }, character.appearanceLocked) },
                    selection?.appearanceId, listOf(CharacterOutfitUi("", stringResource(R.string.iv2_host_no_outfit), "")) +
                        state.chapter?.outfits.orEmpty().map { CharacterOutfitUi(it.id, it.name, it.detail) }, selection?.outfitId.orEmpty())
            }.orEmpty(), notices, !state.busy), actions)
        HostPage.SETTINGS -> MoReadSecondaryPage(title = stringResource(R.string.iv2_generation_settings), onBack = actions::onBack) {
            item { TextButton(onOpenImageSettings) { Text(stringResource(R.string.iv2_host_configure)) } }
            item { TextButton(onOpenCharacterLibrary) { Text(stringResource(R.string.iv2_host_character_library)) } }
            item { TextButton(viewModel::reload, enabled = !state.busy) { Text(stringResource(R.string.iv2_host_refresh)) } }
            state.chapter?.schemes.orEmpty().forEach { option -> item {
                Row { RadioButton(option.id == state.schemeId, { viewModel.scheme(option.id) }, enabled = !state.busy); Text(option.name) }
            } }
            item { Text(settings.model + " · " + settings.dimensions) }
            if (notices.isNotEmpty()) item { notices.forEach { Text(it.message, color = MaterialTheme.colorScheme.error) } }
            if (session != null && changed) item {
                TextButton({ confirmation = HostConfirmation(R.string.iv2_host_update_note) { viewModel.updateSnapshot() } }, enabled = !state.busy) {
                    Text(stringResource(R.string.iv2_host_update_snapshot))
                }
            }
        }
    }
    confirmation?.let { pending -> AlertDialog(onDismissRequest = { confirmation = null },
        text = { Text(if (pending.message == R.string.iv2_host_adopt_selected_confirm) {
            stringResource(R.string.iv2_host_adopt_selected_confirm, uiShots.count { it.hasSelectedAdoptableCandidate })
        } else stringResource(pending.message)) },
        confirmButton = { TextButton({ confirmation = null; pending.action() }, enabled = !state.busy) {
            Text(stringResource(if (pending.unknown) R.string.iv2_host_confirm_not_completed else R.string.iv2_host_confirm))
        } }, dismissButton = { TextButton({ confirmation = null }) { Text(stringResource(R.string.iv2_host_cancel)) } }) }
    editing?.let { id -> uiShots.firstOrNull { it.id == id }?.let { shot ->
        IllustrationPromptEditor(shot, { editing = null }) { positive, negative, characters ->
            editing = null; viewModel.editPrompt(id, positive, negative, characters)
        }
    } }
    reconciling?.let { id -> AlertDialog(onDismissRequest = { reconciling = null },
        title = { Text(stringResource(R.string.iv2_host_reconcile)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(stringResource(R.string.iv2_host_pending_note))
            if (state.pendingOptions.isEmpty()) Text(stringResource(R.string.iv2_host_no_formal_match))
            state.pendingOptions.forEachIndexed { index, asset ->
                coil3.compose.AsyncImage(model = java.io.File(asset.path), contentDescription = null,
                    modifier = Modifier.fillMaxWidth().height(160.dp))
                TextButton({ asset.assetId?.let { viewModel.resolvePending(id, it) }; reconciling = null }, enabled = !state.busy,
                    modifier = Modifier.testTag("iv2-pending-option-${asset.assetId}")) {
                    Text(stringResource(R.string.iv2_host_formal_match, index + 1))
                }
            }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } }, confirmButton = { TextButton({ reconciling = null }) { Text(stringResource(R.string.iv2_host_cancel)) } }) }
}
