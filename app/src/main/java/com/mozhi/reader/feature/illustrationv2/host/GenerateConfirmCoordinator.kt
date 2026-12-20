package com.mozhi.reader.feature.illustrationv2.host

import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatOptions
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.client.ResolvedChatClient
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.director.DirectorPromptBuilder
import com.mozhi.reader.ai.illustrationv2.*
import com.mozhi.reader.ai.lorebook.ActiveLore
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.illustrationv2.IllustrationSessionRepository
import com.mozhi.reader.core.illustrationv2.host.*
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class IllustrationHostState(
    val chapter: HostChapterContext? = null,
    val drafts: List<SelectedPassage> = emptyList(),
    val selections: List<HostCharacterSelection> = emptyList(),
    val schemeId: String = "",
    val instruction: String = "",
    val sessions: List<GenerationSession> = emptyList(),
    val session: GenerationSession? = null,
    val liveInput: GenerationSessionInput? = null,
    val lore: LoreUiState = LoreUiState(),
    val busy: Boolean = false,
    val pickingChapter: Boolean = false,
    val error: String? = null,
    val warnings: List<String> = emptyList(),
    val pendingOptions: List<SessionAsset> = emptyList(),
    val splitProposals: List<ProposedShot> = emptyList(),
    val splitInput: GenerationSessionInput? = null,
    val candidateCount: Int = 1,
    val pendingSuggestions: Int = 0,
    val analysisPaused: Boolean = false,
    val adopting: Boolean = false,
    val adoptMessage: String? = null,
    val skipGenerateConfirm: Boolean = false
)

data class LoreUiState(
    val entries: List<LoreEntry> = emptyList(),
    val warning: String? = null,
    val directorName: String = "",
    val directorPresets: List<DirectorPreset> = emptyList(),
    val activeDirectorId: String? = null,
    val followModelType: Boolean = true,
    val stDirectorPresets: List<com.mozhi.reader.ai.stpreset.StPresetDocument> = emptyList(),
    val activeStDirectorId: String? = null
)

data class GenerateConfirmTarget(
    val shotId: String,
    val title: String,
    val positive: String,
    val negative: String,
    val loreHits: List<FrozenLoreHit> = emptyList(),
    val presetId: String = "",
    val presetName: String = ""
)

data class GenerateConfirmContext(
    val schemeId: String = "",
    val characterNotes: List<Pair<String, String>> = emptyList(),
    val instruction: String = "",
    val selectionByShot: Map<String, String> = emptyMap(),
    val windowByShot: Map<String, String> = emptyMap()
)

data class GenerateConfirmLoreChip(
    val id: String,
    val title: String,
    val constant: Boolean,
    val matchedKeys: List<String> = emptyList(),
    val content: String = "",
    val order: Int = 100,
    val selected: Boolean = false,
    val hit: Boolean = false
)

data class GenerateConfirmShotState(
    val target: GenerateConfirmTarget,
    val presetId: String,
    val presetName: String,
    val chips: List<GenerateConfirmLoreChip>,
    val positive: String,
    val negative: String,
    val baselinePresetId: String,
    val baselineChipIds: Set<String>,
    val repolished: Boolean = false
) {
    val selectedChipIds: Set<String> get() = chips.filter { it.selected }.map { it.id }.toSet()
    val needsRepolish: Boolean get() = presetId != baselinePresetId || selectedChipIds != baselineChipIds
    val promptChanged: Boolean get() = positive != target.positive || negative != target.negative
    val canConfirm: Boolean get() = !needsRepolish && positive.isNotBlank()
}

data class GenerateConfirmState(
    val shots: List<GenerateConfirmShotState>,
    val presets: List<DirectorPreset>,
    val activeShotId: String,
    val expectedImages: Int,
    val polishing: Boolean = false,
    val confirming: Boolean = false,
    val error: String? = null
) {
    val active: GenerateConfirmShotState?
        get() = shots.firstOrNull { it.target.shotId == activeShotId } ?: shots.firstOrNull()
    val canRepolish: Boolean get() = !polishing && !confirming && active != null
    val canConfirm: Boolean get() = !polishing && !confirming && shots.isNotEmpty() && shots.all { it.canConfirm }
}

data class GenerateConfirmPolishRequest(
    val shotId: String,
    val preset: DirectorPresetSnapshot,
    val constant: List<ActiveLore>,
    val triggered: List<ActiveLore>,
    val characterNotes: List<Pair<String, String>> = emptyList(),
    val window: String = "",
    val selection: String = "",
    val instruction: String = "",
    val schemeId: String = ""
)

data class GenerateConfirmPolishResult(val positive: String, val negative: String)

interface GenerateConfirmPolisher {
    suspend fun polish(request: GenerateConfirmPolishRequest): GenerateConfirmPolishResult
}

interface GenerateConfirmPromptSaver {
    suspend fun save(shotId: String, positive: String, negative: String)
}

/**
 * Pure state machine behind the pre-generation confirmation dialog. It owns preset/lore chips,
 * editable prompt fields and the save-then-generate hand-off so it can be tested without Compose.
 */
class GenerateConfirmCoordinator(
    targets: List<GenerateConfirmTarget>,
    presets: List<DirectorPreset>,
    availableLore: List<LoreEntry>,
    private val context: GenerateConfirmContext,
    private val polisher: GenerateConfirmPolisher,
    private val promptSaver: GenerateConfirmPromptSaver,
    private val generator: (List<String>) -> Unit,
    expectedImages: Int = targets.size,
    private val onFinished: () -> Unit = {}
) {
    private val resolvedPresets = presets.ifEmpty { DirectorPresets.builtIn() }
    private val initialShots = targets.map { buildShotState(it, availableLore) }
    private val _state = MutableStateFlow(
        GenerateConfirmState(
            shots = initialShots,
            presets = resolvedPresets,
            activeShotId = initialShots.firstOrNull()?.target?.shotId.orEmpty(),
            expectedImages = expectedImages
        )
    )
    val state: StateFlow<GenerateConfirmState> = _state.asStateFlow()

    private fun buildShotState(target: GenerateConfirmTarget, availableLore: List<LoreEntry>): GenerateConfirmShotState {
        val preset = resolvedPresets.firstOrNull { it.id == target.presetId }
            ?: resolvedPresets.firstOrNull { it.name == target.presetName }
            ?: resolvedPresets.first()
        val chips = buildChips(target, availableLore)
        return GenerateConfirmShotState(
            target = target,
            presetId = preset.id,
            presetName = preset.name,
            chips = chips,
            positive = target.positive,
            negative = target.negative,
            baselinePresetId = preset.id,
            baselineChipIds = chips.filter { it.selected }.map { it.id }.toSet()
        )
    }

    private fun buildChips(target: GenerateConfirmTarget, availableLore: List<LoreEntry>): List<GenerateConfirmLoreChip> {
        val available = availableLore.filter { it.enabled && it.content.isNotBlank() }.associateBy { it.id }
        val hits = target.loreHits.distinctBy { it.id }.map { hit ->
            val entry = available[hit.id]
            GenerateConfirmLoreChip(
                id = hit.id,
                title = hit.title.ifBlank { entry?.title.orEmpty().ifBlank { hit.id } },
                constant = hit.constant,
                matchedKeys = hit.matchedKeys,
                content = entry?.content?.takeIf(String::isNotBlank) ?: hit.contentPreview,
                order = entry?.order ?: 100,
                selected = true,
                hit = true
            )
        }
        val hitIds = hits.map { it.id }.toSet()
        val extras = available.values.filterNot { it.id in hitIds }
            .sortedWith(compareBy<LoreEntry> { !it.isConstant }.thenBy { it.order }.thenBy { it.id })
            .map { entry ->
                GenerateConfirmLoreChip(
                    id = entry.id,
                    title = entry.title.ifBlank { entry.id },
                    constant = entry.isConstant,
                    content = entry.content,
                    order = entry.order,
                    selected = false,
                    hit = false
                )
            }
        val orderedHits = hits.sortedWith(
            compareBy<GenerateConfirmLoreChip> { !it.constant }.thenBy { it.order }.thenBy { it.title }
        )
        return orderedHits + extras
    }

    fun selectTarget(shotId: String) {
        val current = _state.value
        if (current.shots.none { it.target.shotId == shotId }) return
        _state.value = current.copy(activeShotId = shotId, error = null)
    }

    fun selectPreset(presetId: String) = updateActive { shot ->
        val preset = _state.value.presets.firstOrNull { it.id == presetId }
        if (preset == null || shot.presetId == presetId) shot
        else shot.copy(presetId = preset.id, presetName = preset.name)
    }

    fun toggleChip(chipId: String) = updateActive { shot ->
        if (shot.chips.none { it.id == chipId }) shot
        else shot.copy(chips = shot.chips.map { if (it.id == chipId) it.copy(selected = !it.selected) else it })
    }

    fun editPositive(value: String) = updateActive { it.copy(positive = value) }

    fun editNegative(value: String) = updateActive { it.copy(negative = value) }

    private fun updateActive(transform: (GenerateConfirmShotState) -> GenerateConfirmShotState) {
        val current = _state.value
        if (current.polishing || current.confirming) return
        val activeId = current.activeShotId
        _state.value = current.copy(
            error = null,
            shots = current.shots.map { if (it.target.shotId == activeId) transform(it) else it }
        )
    }

    suspend fun repolish(): Boolean {
        val current = _state.value
        val shot = current.active ?: return false
        if (current.polishing || current.confirming) return false
        val preset = current.presets.firstOrNull { it.id == shot.presetId } ?: return false
        _state.value = current.copy(polishing = true, error = null)
        return try {
            val selected = shot.chips.filter { it.selected }
            val result = polisher.polish(
                GenerateConfirmPolishRequest(
                    shotId = shot.target.shotId,
                    preset = DirectorPresetSnapshot.from(preset),
                    constant = selected.filter { it.constant }.map { it.toActiveLore(true) },
                    triggered = selected.filterNot { it.constant }.map { it.toActiveLore(false) },
                    characterNotes = context.characterNotes,
                    window = context.windowByShot[shot.target.shotId].orEmpty(),
                    selection = context.selectionByShot[shot.target.shotId].orEmpty(),
                    instruction = context.instruction,
                    schemeId = context.schemeId
                )
            )
            val latest = _state.value
            _state.value = latest.copy(
                polishing = false,
                shots = latest.shots.map { item ->
                    if (item.target.shotId != shot.target.shotId) item
                    else item.copy(
                        positive = result.positive,
                        negative = result.negative,
                        baselinePresetId = item.presetId,
                        baselineChipIds = item.selectedChipIds,
                        repolished = true
                    )
                }
            )
            true
        } catch (cancelled: CancellationException) {
            _state.value = _state.value.copy(polishing = false)
            throw cancelled
        } catch (error: Exception) {
            _state.value = _state.value.copy(polishing = false, error = error.message ?: error.javaClass.simpleName)
            false
        }
    }

    suspend fun confirm(): Boolean {
        val current = _state.value
        if (!current.canConfirm) return false
        _state.value = current.copy(confirming = true, error = null)
        return try {
            for (shot in current.shots) {
                if (shot.promptChanged) promptSaver.save(shot.target.shotId, shot.positive, shot.negative)
            }
            generator(current.shots.map { it.target.shotId })
            _state.value = _state.value.copy(confirming = false)
            onFinished()
            true
        } catch (cancelled: CancellationException) {
            _state.value = _state.value.copy(confirming = false)
            throw cancelled
        } catch (error: Exception) {
            _state.value = _state.value.copy(confirming = false, error = error.message ?: error.javaClass.simpleName)
            false
        }
    }

    private fun GenerateConfirmLoreChip.toActiveLore(constant: Boolean) = ActiveLore(
        id = id,
        title = title,
        order = order,
        content = content,
        constant = constant,
        matchedKeys = matchedKeys
    )
}

/** Routes a generation trigger to the confirmation dialog or straight to the original chain. */
object GenerateConfirmGate {
    fun dispatch(skipGenerateConfirm: Boolean, openDialog: () -> Unit, generateDirectly: () -> Unit): Boolean {
        if (skipGenerateConfirm) {
            generateDirectly()
            return false
        }
        openDialog()
        return true
    }
}

internal fun buildGenerateConfirmTargets(
    session: GenerationSession,
    shotTitles: Map<String, String>,
    shotIds: List<String>
): List<GenerateConfirmTarget> = shotIds.mapNotNull { shotId ->
    val shot = session.shots.firstOrNull { it.id == shotId } ?: return@mapNotNull null
    val version = shot.versions.firstOrNull { it.id == shot.activeVersionId } ?: return@mapNotNull null
    val prompt = version.frozenPrompt
    GenerateConfirmTarget(
        shotId = shotId,
        title = shotTitles[shotId]?.takeIf(String::isNotBlank) ?: shotId,
        positive = prompt.positive,
        negative = prompt.negative,
        loreHits = prompt.loreHits,
        presetId = prompt.directorPresetId,
        presetName = prompt.directorPresetName
    )
}

internal fun buildGenerateConfirmContext(session: GenerationSession): GenerateConfirmContext {
    val input = session.input
    return GenerateConfirmContext(
        schemeId = input.schemeId,
        characterNotes = input.characterSnapshot.map { snapshot ->
            snapshot.name.ifBlank { snapshot.key } to listOf(snapshot.appearance, snapshot.wardrobe)
                .filter(String::isNotBlank).joinToString(", ")
        },
        instruction = input.recipe.taskInstruction,
        selectionByShot = session.shots.associate { shot ->
            shot.id to input.passages.filter { it.id in shot.passageIds }
                .joinToString("\n\n") { it.text.trim() }
        },
        windowByShot = session.shots.associate { it.id to it.loreWindow.trim() }
    )
}

internal fun availableGenerateConfirmLore(state: IllustrationHostState, bookId: Long): List<LoreEntry> {
    val library = state.lore.entries.filter {
        it.enabled && it.content.isNotBlank() && (it.scope == LoreScope.GLOBAL || it.bookId == bookId)
    }
    val chapter = state.chapter?.lore.orEmpty().filter { it.enabled && it.content.isNotBlank() }
    return (library + chapter).distinctBy { it.id }
}

/** Re-opens an approved/paused shot for editing, saves the prompt and approves the new fingerprint. */
internal suspend fun saveAndApproveEditedPrompt(
    sessions: IllustrationSessionRepository,
    service: IllustrationSessionService,
    sessionId: String,
    shotId: String,
    positive: String,
    negative: String
) {
    val session = sessions.get(sessionId)
    val shot = session.shots.firstOrNull { it.id == shotId } ?: error("Shot not found.")
    val active = shot.versions.firstOrNull { it.id == shot.activeVersionId } ?: error("Active version missing.")
    if (shot.status != ShotStatus.REVIEW) {
        sessions.update(sessionId) { current ->
            current.copy(shots = current.shots.map { item ->
                if (item.id == shotId && item.status in setOf(ShotStatus.APPROVED, ShotStatus.PAUSED)) {
                    item.copy(status = ShotStatus.REVIEW)
                } else item
            })
        }
    }
    val preview = service.editPrompt(sessionId, shotId, positive, negative, active.frozenPrompt.character)
    val fingerprint = preview.frozenPrompt?.fingerprint ?: error("Edited prompt was not saved.")
    service.approve(sessionId, shotId, fingerprint)
}

internal fun NovelAiIllustrationViewModel.createGenerateConfirmCoordinator(
    sessionId: String,
    targets: List<GenerateConfirmTarget>,
    context: GenerateConfirmContext,
    presets: List<DirectorPreset>,
    availableLore: List<LoreEntry>,
    expectedImages: Int = targets.size,
    onFinished: () -> Unit = {}
): GenerateConfirmCoordinator = GenerateConfirmCoordinator(
    targets = targets,
    presets = presets,
    availableLore = availableLore,
    context = context,
    polisher = generateConfirmPolisher,
    promptSaver = object : GenerateConfirmPromptSaver {
        override suspend fun save(shotId: String, positive: String, negative: String) {
            saveAndApproveEditedPrompt(runtime.sessions, runtime.service, sessionId, shotId, positive, negative)
        }
    },
    generator = { ids -> generate(ids) },
    expectedImages = expectedImages,
    onFinished = onFinished
)

internal class DirectorLlmPolisher(private val clients: AiClientFactory) : GenerateConfirmPolisher {
    override suspend fun polish(request: GenerateConfirmPolishRequest): GenerateConfirmPolishResult {
        val preset = request.preset
        require(preset.systemPrompt.isNotBlank()) { "Director preset has no system prompt." }
        val messages = DirectorPromptBuilder.build(
            preset, request.constant, request.triggered, request.characterNotes,
            request.window, request.selection, request.instruction
        )
        val chat = clients.forRole(ModelRole.IMAGE_PROMPT)
        val options = chat.options.copy(
            temperature = preset.temperature ?: chat.options.temperature,
            topP = preset.topP ?: chat.options.topP,
            maxTokens = preset.maxTokens ?: chat.options.maxTokens,
            reasoning = null
        )
        val raw = callDirector(chat, messages, options, preset)
        val scene = DirectorPromptBuilder.cleanOutput(preset, raw)
        AsyncStatusReplyGuard.requireNotStatusReply(scene)
        require(scene.isNotBlank()) { "Director returned an empty prompt." }
        val capabilities = clients.imageGeneration(request.schemeId).client.capabilities
        val positive = DirectorPromptBuilder.composePositive(preset, scene)
        val negative = DirectorPromptBuilder.composeNegative(preset, capabilities)
        validateDirectedFields(positive, negative, preset.targetModelType, capabilities)
        return GenerateConfirmPolishResult(positive, negative)
    }

    private suspend fun callDirector(
        chat: ResolvedChatClient,
        messages: List<ChatMessage>,
        options: ChatOptions,
        preset: DirectorPresetSnapshot
    ): String {
        return try {
            com.mozhi.reader.ai.client.ChatStreamSupport.chatStreamingWithRetry(chat.client, messages, options)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            val last = messages.lastOrNull()
            if (last?.role != ChatRole.ASSISTANT) throw error
            val raw = com.mozhi.reader.ai.client.ChatStreamSupport
                .chatStreamingWithRetry(chat.client, messages.dropLast(1), options).trim()
            val prefill = preset.prefill.trim()
            if (prefill.isNotEmpty() && !raw.startsWith(prefill, ignoreCase = true)) prefill + raw else raw
        }
    }
}

object UnconfiguredGenerateConfirmPolisher : GenerateConfirmPolisher {
    override suspend fun polish(request: GenerateConfirmPolishRequest): GenerateConfirmPolishResult =
        error("Generate confirm polisher is not configured.")
}

@Module
@InstallIn(SingletonComponent::class)
object GenerateConfirmModule {
    @Provides
    fun provideGenerateConfirmPolisher(clients: AiClientFactory): GenerateConfirmPolisher = DirectorLlmPolisher(clients)
}