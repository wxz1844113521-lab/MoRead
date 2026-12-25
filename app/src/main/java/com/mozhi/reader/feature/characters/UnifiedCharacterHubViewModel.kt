package com.mozhi.reader.feature.characters

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.mozhi.reader.R
import com.mozhi.reader.ai.audiobook.AudiobookRoleExtractor
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.CharacterAnchorStore
import com.mozhi.reader.ai.media.ImagePromptComposer
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.novel.CharacterWardrobeEntry
import com.mozhi.reader.ai.novel.NovelPendingOutfit
import com.mozhi.reader.ai.novel.NovelStageRepository
import com.mozhi.reader.ai.novel.NovelWorkbenchRepository
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.database.entity.TtsVoiceEntity
import com.mozhi.reader.core.illustration.vision.CharacterAppearanceSplitter
import com.mozhi.reader.core.illustration.vision.CharacterCardMeta
import com.mozhi.reader.core.illustration.vision.StoryLookPatch
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.library.AudiobookEngine
import com.mozhi.reader.core.library.AudiobookRepository
import com.mozhi.reader.core.library.AudiobookRoleKind
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.speech.SystemTtsSpeaker
import com.mozhi.reader.core.speech.SystemTtsVoiceInfo
import com.mozhi.reader.core.speech.TtsEngineMode
import com.mozhi.reader.core.speech.TtsSettingsStore
import com.mozhi.reader.core.speech.TtsVoiceRepository
import com.mozhi.reader.core.speech.VoicePoolAutoCaster
import com.mozhi.reader.core.speech.withSystemVoiceId
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UnifiedCharacterHubState(
    val bookId: Long = -1L,
    val cards: List<UnifiedCharacterCard> = emptyList(),
    val looks: List<LookSpec> = emptyList(),
    val gallery: List<IllustrationEntity> = emptyList(),
    val aiVoices: List<TtsVoiceEntity> = emptyList(),
    val systemVoices: List<SystemTtsVoiceInfo> = emptyList(),
    val storyLooks: Map<String, StoryLookPatch> = emptyMap(),
    val wardrobeEntries: List<CharacterWardrobeEntry> = emptyList(),
    val wardrobeHandlingSignature: String? = null,
    val busy: Boolean = false,
    val notice: String? = null,
    val error: String? = null,
    val previewPath: String? = null,
    val exportedPackJson: String? = null
)

/**
 * Shared Hilt ViewModel backing both Book Detail "Characters & Voices" and Illustration Center
 * "Characters". One save updates illustration DNA, split permanent/outfit store, look timeline,
 * reference images, and audiobook/tap-to-speak/stage voice bindings together.
 */
@HiltViewModel
class UnifiedCharacterHubViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val runtime: NovelAiIllustrationRuntime,
    private val workbench: NovelWorkbenchRepository,
    private val consistency: ImageConsistencyRepository,
    private val illustrations: IllustrationRepository,
    private val audiobookRepository: AudiobookRepository,
    private val roleExtractor: AudiobookRoleExtractor,
    private val voiceRepository: TtsVoiceRepository,
    private val voicePoolAutoCaster: VoicePoolAutoCaster,
    private val systemTtsSpeaker: SystemTtsSpeaker,
    private val ttsSettingsStore: TtsSettingsStore,
    private val mediaService: AiMediaGenerationService,
    private val promptComposer: ImagePromptComposer,
    private val novelStageRepository: NovelStageRepository,
    private val database: MoReadDatabase
) : ViewModel() {
    private val _state = MutableStateFlow(UnifiedCharacterHubState())
    val state = _state.asStateFlow()
    internal val anchorGenerator = CharacterAnchorGenerationController(context, runtime, viewModelScope)
    private var currentBookId: Long = -1L
    private var wardrobeJob: Job? = null
    private val zhSummaryCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val translatingKeys = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            CharacterAnchorStore.sharedVersionFlow.drop(1).collect {
                val bookId = currentBookId; if (bookId <= 0L) return@collect
                val paths = runCatching { loadValidAnchorPaths(context, bookId) }.getOrDefault(emptyMap())
                _state.update { s -> if (s.bookId != bookId) s else s.copy(cards = applyAnchorsToCards(s.cards, paths)) }
            }
        }
    }

    fun open(bookId: Long) {
        if (bookId <= 0L) return
        val changed = currentBookId != bookId
        currentBookId = bookId
        if (changed) {
            _state.update { it.copy(bookId = bookId, wardrobeEntries = emptyList(), wardrobeHandlingSignature = null, notice = null, error = null) }
            observeWardrobe(bookId)
        } else if (wardrobeJob?.isActive != true) {
            observeWardrobe(bookId)
        }
        refresh()
    }

    private fun observeWardrobe(bookId: Long) {
        wardrobeJob?.cancel()
        wardrobeJob = viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                novelStageRepository.observeStatus(bookId, 0)
                    .map { it.wardrobeCharacters }
                    .distinctUntilChanged()
                    .collect { entries ->
                        _state.update { s ->
                            if (s.bookId != bookId) s else s.copy(
                                wardrobeEntries = entries,
                                cards = applyWardrobeToCards(s.cards, entries)
                            )
                        }
                    }
            }.onFailure { err ->
                if (err is CancellationException) throw err
            }
        }
    }

    fun refresh() {
        val bookId = currentBookId
        if (bookId <= 0L) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { loadSnapshot(bookId) }
                .onSuccess { snap -> _state.value = snap }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    _state.update { it.copy(error = err.message ?: err.javaClass.simpleName) }
                }
        }
    }

    private suspend fun loadSnapshot(bookId: Long): UnifiedCharacterHubState {
        val entities = workbench.dao.characters(bookId)
        val metas = runtime.characterCards.cardsForBook(bookId)
        val looks = runCatching { consistency.looks(bookId) }.getOrDefault(emptyList())
        val gallery = runCatching { illustrations.observeForBook(bookId).first() }.getOrDefault(emptyList())
        val roles = audiobookRepository.getRoles(bookId)
        val aiVoices = runCatching { voiceRepository.voices.first() }.getOrDefault(emptyList())
        val settings = ttsSettingsStore.current()
        val systemVoices = runCatching { systemTtsSpeaker.voices(settings.systemEnginePackage) }.getOrDefault(emptyList())
        val narrativeRoles = runCatching { runtime.characterAnalysis.document().rolesFor(bookId) }.getOrDefault(emptyMap())
        val storyLooks = runCatching { runtime.storyLooks.patchesForBook(bookId) }.getOrDefault(emptyMap())
        val wardrobeEntries = runCatching { novelStageRepository.observeStatus(bookId, 0).first().wardrobeCharacters }
            .getOrDefault(_state.value.wardrobeEntries.takeIf { _state.value.bookId == bookId }.orEmpty())
        val defaultEngine = if (settings.engineMode == TtsEngineMode.SYSTEM) AudiobookEngine.SYSTEM.name else AudiobookEngine.AI.name
        val baseCards = buildUnifiedCharacterCards(
            characters = entities, cardMetas = metas, looks = looks, gallery = gallery,
            audiobookRoles = roles, aiVoices = aiVoices, systemVoices = systemVoices,
            narrativeRoles = narrativeRoles, storyLooks = storyLooks,
            defaultVoiceLabel = context.getString(R.string.sw_char_voice_default),
            unboundVoiceLabel = context.getString(R.string.sw_char_voice_unbound),
            defaultEngine = defaultEngine
        ).map { card ->
            val raw = dedupeCharacterSummary(card.permanentAppearance.ifBlank { card.legacyAppearance }, card.defaultOutfit)
            val cached = zhSummaryCache[summaryCacheKey(bookId, card.characterKey, raw)]
            if (cached != null) card.copy(localizedSummary = cached) else card
        }
        val anchorPaths = runCatching { loadValidAnchorPaths(context, bookId) }.getOrDefault(emptyMap())
        val cards = applyAnchorsToCards(applyWardrobeToCards(baseCards, wardrobeEntries), anchorPaths)
        scheduleEnglishSummaryTranslations(bookId, cards)
        return _state.value.copy(
            bookId = bookId,
            cards = cards,
            looks = looks,
            gallery = gallery,
            aiVoices = aiVoices,
            systemVoices = systemVoices,
            storyLooks = storyLooks,
            wardrobeEntries = wardrobeEntries
        )
    }

    fun saveCard(draft: UnifiedCharacterDraft, chapterIndex: Int = 0, onDone: () -> Unit = {}) {
        val bookId = currentBookId
        if (bookId <= 0L || draft.name.isBlank()) return
        launchBusy {
            val existingRole = draft.audiobookRoleId?.let { id ->
                audiobookRepository.getRoles(bookId).firstOrNull { it.id == id }
            }
            val isNarrator = existingRole?.kind == AudiobookRoleKind.NARRATOR.name
            val resolvedKey = draft.characterKey?.takeIf(String::isNotBlank) ?: "manual-${UUID.randomUUID()}"
            val cleanOutfit = if (draft.outfitCleared) "" else draft.defaultOutfit.trim()
            val combinedAppearance = CharacterAppearanceSplitter.combine(draft.permanentAppearance, cleanOutfit, !draft.outfitCleared)
            val now = System.currentTimeMillis()
            val refs = draft.referenceIds.map(String::trim).filter(String::isNotEmpty).distinct().take(CharacterCardMeta.MAX_REFERENCE_IMAGES)

            if (!isNarrator) {
                database.withTransaction {
                    val existing = workbench.dao.characters(bookId).firstOrNull { it.characterKey == resolvedKey }
                    val entity = (existing ?: NovelWorkbenchCharacterEntity(
                        bookId = bookId,
                        characterKey = resolvedKey,
                        name = draft.name.trim(),
                        sinceChapter = chapterIndex.coerceAtLeast(0),
                        updatedAt = now
                    )).copy(
                        name = draft.name.trim(),
                        aliases = draft.aliases.trim(),
                        appearance = combinedAppearance.ifBlank { if (draft.outfitCleared) draft.permanentAppearance.trim() else "" },
                        confirmed = true,
                        appearanceLocked = draft.appearanceLocked && (draft.permanentAppearance.isNotBlank() || combinedAppearance.isNotBlank()),
                        updatedAt = now
                    )
                    workbench.dao.saveCharacter(entity)

                    val looks = consistency.looks(bookId).filter { it.characterKey == resolvedKey }
                    val currentLook = looks.firstOrNull { it.sinceChapter == chapterIndex }
                    if (currentLook == null || currentLook.source == "manual") {
                        consistency.saveLook(
                            bookId,
                            (currentLook ?: LookSpec(
                                id = UUID.randomUUID().toString(),
                                characterKey = resolvedKey,
                                name = entity.name,
                                sinceChapter = chapterIndex.coerceAtLeast(0),
                                source = "manual"
                            )).copy(
                                name = entity.name,
                                natural = combinedAppearance,
                                referenceIds = refs,
                                source = "manual"
                            )
                        )
                    }
                }
            }
            runtime.characterCards.saveCard(
                bookId,
                CharacterCardMeta(
                    characterKey = resolvedKey,
                    permanentAppearance = draft.permanentAppearance.trim(),
                    defaultOutfit = cleanOutfit,
                    outfitCleared = draft.outfitCleared,
                    referenceIds = refs,
                    gender = draft.gender,
                    updatedAt = now
                )
            )
            syncCharacterVoiceBinding(bookId, resolvedKey, draft, isNarrator, audiobookRepository)
            _state.value = loadSnapshot(bookId).copy(notice = context.getString(R.string.sw_char_saved_notice))
            withContext(Dispatchers.Main) { onDone() }
        }
    }

    fun deleteCard(card: UnifiedCharacterCard, onDone: () -> Unit = {}) {
        val bookId = currentBookId
        if (bookId <= 0L || card.isNarrator) return
        launchBusy {
            database.withTransaction {
                workbench.dao.deleteCharacter(bookId, card.characterKey)
                database.imageConsistencyDao().looks(bookId)
                    .filter { it.characterKey == card.characterKey }
                    .forEach { database.imageConsistencyDao().deleteLook(it.id) }
            }
            runtime.characterCards.deleteCard(bookId, card.characterKey)
            card.audiobookRoleId?.let { audiobookRepository.deleteRole(it) }
            _state.value = loadSnapshot(bookId)
            withContext(Dispatchers.Main) { onDone() }
        }
    }

    fun deleteLook(lookId: String) {
        val bookId = currentBookId
        if (bookId <= 0L || lookId.isBlank()) return
        launchBusy {
            database.imageConsistencyDao().deleteLook(lookId)
            _state.value = loadSnapshot(bookId)
        }
    }

    fun extractFromChapters() {
        val bookId = currentBookId
        if (bookId <= 0L) return
        launchBusy {
            _state.update { it.copy(notice = context.getString(R.string.sw_char_extract_started)) }
            val result = roleExtractor.extract(bookId, useAi = true, existingRoles = audiobookRepository.getRoles(bookId))
            audiobookRepository.replaceRoles(bookId, result.roles)
            val characters = workbench.dao.characters(bookId)
            characters.forEach { entity ->
                if (entity.appearance.isNotBlank() && runtime.characterCards.card(bookId, entity.characterKey) == null) {
                    runtime.characterCards.applyExtractedAppearance(bookId, entity.characterKey, entity.appearance)
                }
            }
            _state.value = loadSnapshot(bookId).copy(notice = context.getString(R.string.sw_char_extract_done))
        }
    }

    fun autoFillFromVoicePool() {
        val bookId = currentBookId
        if (bookId <= 0L) return
        launchBusy {
            val result = voicePoolAutoCaster.fillMissingForBook(bookId)
            val notice = when {
                result.poolEmpty -> context.getString(R.string.sw_char_autofill_empty)
                result.filledCount == 0 -> context.getString(R.string.sw_char_autofill_none)
                else -> context.getString(R.string.sw_char_autofill_done, result.filledCount)
            }
            _state.value = loadSnapshot(bookId).copy(notice = notice)
        }
    }

    fun previewVoice(engine: String, voiceId: String) {
        val bookId = currentBookId
        if (bookId <= 0L) return
        if (engine == AudiobookEngine.AI.name && voiceId.isBlank()) {
            _state.update { it.copy(notice = context.getString(R.string.sw_char_voice_preview_need_voice)) }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                if (engine == AudiobookEngine.SYSTEM.name) {
                    systemTtsSpeaker.speak(context.getString(R.string.sw_voice_preview_sample), ttsSettingsStore.current().withSystemVoiceId(voiceId))
                    null
                } else {
                    mediaService.synthesizeSpeech(bookId, context.getString(R.string.sw_voice_preview_sample), voiceId = voiceId).path
                }
            }.onSuccess { path ->
                if (path != null) _state.update { it.copy(previewPath = path) }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                _state.update { it.copy(error = context.getString(R.string.sw_char_voice_preview_failed, err.message ?: err.javaClass.simpleName)) }
            }
        }
    }

    fun importReferenceUri(uri: Uri, onImported: (String) -> Unit) {
        val bookId = currentBookId
        if (bookId <= 0L) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val dir = File(context.filesDir, "nai-vision/character-refs/$bookId").apply { mkdirs() }
                val dest = File(dir, "ref-${UUID.randomUUID()}.jpg")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                } ?: error("Cannot read image")
                dest.absolutePath
            }.onSuccess { path ->
                withContext(Dispatchers.Main) { onImported(path) }
            }.onFailure { err ->
                _state.update { it.copy(error = err.message ?: err.javaClass.simpleName) }
            }
        }
    }

    fun exportPack() {
        val (count, json) = encodeCharacterCardPack(_state.value.cards)
        _state.update { it.copy(exportedPackJson = json, notice = context.getString(R.string.sw_pack_exported, count)) }
    }

    fun importPack(rawJson: String) {
        val bookId = currentBookId
        if (bookId <= 0L) return
        launchBusy {
            val counts = importCharacterCardPack(bookId, rawJson, workbench, runtime) { key, draft ->
                syncCharacterVoiceBinding(bookId, key, draft, false, audiobookRepository)
            }
            _state.value = loadSnapshot(bookId).copy(notice = context.getString(R.string.sw_pack_imported, counts.added, counts.updated))
        }
    }

    /** Switches a character's active outfit book-wide (pass BASE_OUTFIT_CHOICE for base sprite, null for auto timeline). */
    fun selectWardrobeOutfit(characterKey: String, signature: String?) {
        val bookId = currentBookId
        if (bookId <= 0L || characterKey.isBlank()) return
        _state.update { s ->
            val updated = updateWardrobePreferredLocal(s.wardrobeEntries, characterKey, signature)
            s.copy(wardrobeEntries = updated, cards = applyWardrobeToCards(s.cards, updated), error = null)
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { persistWardrobeOutfitChoice(context, novelStageRepository, bookId, characterKey, signature) }
                .onSuccess { notice -> _state.update { it.copy(notice = notice) } }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    _state.update { it.copy(error = err.message ?: err.javaClass.simpleName) }
                }
        }
    }

    /** Generates an undrawn wardrobe outfit sprite in the background and archives it into the wardrobe. */
    fun drawWardrobeOutfit(pending: NovelPendingOutfit) {
        val bookId = currentBookId
        if (bookId <= 0L || _state.value.wardrobeHandlingSignature != null) return
        _state.update { it.copy(wardrobeHandlingSignature = pending.signature, error = null, notice = null) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val outcome = executeWardrobeOutfitDraw(context, novelStageRepository, bookId, pending)
                _state.value = loadSnapshot(bookId).copy(
                    wardrobeHandlingSignature = null,
                    notice = outcome.notice,
                    error = outcome.error
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (err: Exception) {
                _state.update { it.copy(wardrobeHandlingSignature = null, error = err.message ?: err.javaClass.simpleName) }
            }
        }
    }

    fun bindVoice(card: UnifiedCharacterCard, engine: String, voiceId: String) {
        saveCard(card.toVoiceBindingDraft(engine, voiceId))
    }

    fun lockVisualAnchor(characterKey: String, imagePath: String, characterName: String = "", sourceLabel: String = "card") {
        val bookId = currentBookId; if (bookId <= 0L || characterKey.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            persistCardVisualAnchor(context, bookId, characterKey, imagePath, characterName, sourceLabel)
                .onSuccess { msg -> _state.update { s -> s.copy(cards = s.cards.map { if (it.characterKey == characterKey) it.copy(visualAnchorPath = imagePath) else it }, notice = msg, error = null) } }
                .onFailure { err -> _state.update { it.copy(error = err.message ?: err.javaClass.simpleName) } }
        }
    }

    fun clearVisualAnchor(characterKey: String, characterName: String = "") {
        val bookId = currentBookId; if (bookId <= 0L || characterKey.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val msg = clearCardVisualAnchor(context, bookId, characterKey, characterName)
            _state.update { s -> s.copy(cards = s.cards.map { if (it.characterKey == characterKey) it.copy(visualAnchorPath = null) else it }, notice = msg, error = null) }
        }
    }

    fun openAnchorGenerator(card: UnifiedCharacterCard) {
        val bookId = currentBookId; if (bookId <= 0L || card.isNarrator) return
        anchorGenerator.openForCharacter(bookId, card, _state.value.looks.filter { it.characterKey == card.characterKey }.maxByOrNull { it.sinceChapter })
    }
    fun onAnchorPortraitCommitted(characterKey: String, characterName: String, path: String) {
        val msg = context.getString(R.string.v141_anchor_notice_locked, characterName.trim().ifBlank { characterKey })
        _state.update { s -> s.copy(cards = s.cards.map { if (it.characterKey == characterKey) it.copy(visualAnchorPath = path) else it }, notice = msg, error = null) }
    }
    private fun summaryCacheKey(bookId: Long, key: String, raw: String): String = "$bookId:$key:${raw.hashCode()}"

    private fun scheduleEnglishSummaryTranslations(bookId: Long, cards: List<UnifiedCharacterCard>) {
        cards.forEach { card ->
            val raw = dedupeCharacterSummary(card.permanentAppearance.ifBlank { card.legacyAppearance }, card.defaultOutfit)
            if (!isEnglishOnlyAppearance(raw) || card.localizedSummary.isNotBlank()) return@forEach
            val cacheKey = summaryCacheKey(bookId, card.characterKey, raw)
            if (zhSummaryCache.containsKey(cacheKey) || !translatingKeys.add(cacheKey)) return@forEach
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val translated = runCatching { promptComposer.translateToChinese(raw) }.getOrNull()?.trim().orEmpty()
                    if (translated.isNotEmpty()) {
                        zhSummaryCache[cacheKey] = translated
                        _state.update { s ->
                            if (s.bookId != bookId) s else s.copy(
                                cards = s.cards.map { c ->
                                    if (c.characterKey == card.characterKey) c.copy(localizedSummary = translated) else c
                                }
                            )
                        }
                    }
                } finally {
                    translatingKeys.remove(cacheKey)
                }
            }
        }
    }

    fun dismissExportPack() { _state.update { it.copy(exportedPackJson = null) } }
    fun consumePreview() { _state.update { it.copy(previewPath = null) } }
    fun clearMessages() { _state.update { it.copy(notice = null, error = null) } }
    private fun launchBusy(block: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null, notice = null) }
        viewModelScope.launch(Dispatchers.IO) {
            try { block() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (err: Exception) { _state.update { it.copy(error = err.message ?: err.javaClass.simpleName) } }
            finally { _state.update { it.copy(busy = false) } }
        }
    }
    override fun onCleared() { wardrobeJob?.cancel(); anchorGenerator.onCleared(); systemTtsSpeaker.stop() }
}
