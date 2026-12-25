package com.mozhi.reader.feature.characters

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.mozhi.reader.R
import com.mozhi.reader.ai.audiobook.AudiobookRoleExtractor
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.ImagePromptComposer
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.novel.NovelWorkbenchRepository
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.database.entity.TtsVoiceEntity
import com.mozhi.reader.core.illustration.vision.CharacterAppearanceSplitter
import com.mozhi.reader.core.illustration.vision.CharacterCardMeta
import com.mozhi.reader.core.illustration.vision.CharacterCardPack
import com.mozhi.reader.core.illustration.vision.CharacterCardPackEntry
import com.mozhi.reader.core.illustration.vision.StoryLookPatch
import com.mozhi.reader.core.illustration.vision.splitAliasTokens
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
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
    private val database: MoReadDatabase
) : ViewModel() {
    private val _state = MutableStateFlow(UnifiedCharacterHubState())
    val state = _state.asStateFlow()
    private var currentBookId: Long = -1L
    private val zhSummaryCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val translatingKeys = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun open(bookId: Long) {
        if (bookId <= 0L) return
        val changed = currentBookId != bookId
        currentBookId = bookId
        if (changed) _state.update { it.copy(bookId = bookId, notice = null, error = null) }
        refresh()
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
        val defaultEngine = if (settings.engineMode == TtsEngineMode.SYSTEM) AudiobookEngine.SYSTEM.name else AudiobookEngine.AI.name
        val cards = buildUnifiedCharacterCards(
            characters = entities,
            cardMetas = metas,
            looks = looks,
            gallery = gallery,
            audiobookRoles = roles,
            aiVoices = aiVoices,
            systemVoices = systemVoices,
            narrativeRoles = narrativeRoles,
            storyLooks = storyLooks,
            defaultVoiceLabel = context.getString(R.string.sw_char_voice_default),
            unboundVoiceLabel = context.getString(R.string.sw_char_voice_unbound),
            defaultEngine = defaultEngine
        ).map { card ->
            val raw = dedupeCharacterSummary(card.permanentAppearance.ifBlank { card.legacyAppearance }, card.defaultOutfit)
            val cached = zhSummaryCache[summaryCacheKey(bookId, card.characterKey, raw)]
            if (cached != null) card.copy(localizedSummary = cached) else card
        }
        scheduleEnglishSummaryTranslations(bookId, cards)
        return _state.value.copy(
            bookId = bookId,
            cards = cards,
            looks = looks,
            gallery = gallery,
            aiVoices = aiVoices,
            systemVoices = systemVoices,
            storyLooks = storyLooks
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
            syncVoiceBinding(bookId, resolvedKey, draft, isNarrator)
            _state.value = loadSnapshot(bookId).copy(notice = context.getString(R.string.sw_char_saved_notice))
            withContext(Dispatchers.Main) { onDone() }
        }
    }

    private suspend fun syncVoiceBinding(
        bookId: Long,
        characterKey: String,
        draft: UnifiedCharacterDraft,
        isNarrator: Boolean
    ) {
        val roles = audiobookRepository.getRoles(bookId)
        val matched = draft.audiobookRoleId?.let { id -> roles.firstOrNull { it.id == id } }
            ?: matchAudiobookRole(characterKey, draft.name, draft.aliases, roles)
        val engine = draft.voiceEngine.ifBlank { AudiobookEngine.AI.name }
        if (matched != null) {
            val updated = matched.copy(
                name = draft.name.trim(),
                aliases = draft.aliases.trim(),
                gender = draft.gender,
                engine = engine,
                voiceId = draft.voiceId,
                characterKey = if (isNarrator) matched.characterKey else characterKey
            )
            if (updated.engine != matched.engine || updated.voiceId != matched.voiceId) {
                audiobookRepository.updateCasting(listOf(updated))
            }
            audiobookRepository.updateRole(updated)
            if (!isNarrator && matched.characterKey != characterKey) {
                audiobookRepository.bindRoleToCharacter(bookId, updated.id, characterKey)
            }
        } else if (!isNarrator) {
            val created = audiobookRepository.addRole(
                AudiobookRoleEntity(
                    bookId = bookId,
                    name = draft.name.trim(),
                    aliases = draft.aliases.trim(),
                    kind = AudiobookRoleKind.CHARACTER.name,
                    gender = draft.gender,
                    engine = engine,
                    voiceId = draft.voiceId,
                    color = "#5C6BC0",
                    sortOrder = roles.size,
                    source = "USER",
                    characterKey = characterKey
                )
            )
            audiobookRepository.bindRoleToCharacter(bookId, created.id, characterKey)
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
        val entries = _state.value.cards.filterNot { it.isNarrator }.map { it.toPackEntry() }
        val json = CharacterCardPack.encode(CharacterCardPack(exportedAt = System.currentTimeMillis(), cards = entries))
        _state.update { it.copy(exportedPackJson = json, notice = context.getString(R.string.sw_pack_exported, entries.size)) }
    }

    fun importPack(rawJson: String) {
        val bookId = currentBookId
        if (bookId <= 0L) return
        launchBusy {
            val pack = CharacterCardPack.decode(rawJson.trim())
            var added = 0
            var updated = 0
            val existingChars = workbench.dao.characters(bookId)
            val now = System.currentTimeMillis()
            pack.cards.filter { it.name.isNotBlank() }.forEach { entry ->
                val cleanName = entry.name.trim()
                val existing = existingChars.firstOrNull {
                    it.characterKey == entry.characterKey || it.name.trim() == cleanName ||
                        splitAliasTokens(it.aliases).contains(cleanName)
                }
                val key = existing?.characterKey ?: entry.characterKey.ifBlank { "import-${UUID.randomUUID()}" }
                if (existing == null) added++ else updated++
                val combined = CharacterAppearanceSplitter.combine(entry.permanentAppearance, entry.defaultOutfit, !entry.outfitCleared)
                workbench.dao.saveCharacter(
                    (existing ?: NovelWorkbenchCharacterEntity(
                        bookId = bookId, characterKey = key, name = cleanName, sinceChapter = 0, updatedAt = now
                    )).copy(
                        name = cleanName, aliases = entry.aliases.ifBlank { existing?.aliases.orEmpty() },
                        appearance = combined.ifBlank { existing?.appearance.orEmpty() },
                        confirmed = true, appearanceLocked = entry.appearanceLocked, updatedAt = now
                    )
                )
                runtime.characterCards.saveCard(
                    bookId,
                    CharacterCardMeta(key, entry.permanentAppearance, entry.defaultOutfit, entry.outfitCleared, entry.referenceIds, entry.gender, now)
                )
                if (entry.voiceId.isNotBlank()) {
                    syncVoiceBinding(bookId, key, entry.toDraft(key, cleanName), isNarrator = false)
                }
            }
            _state.value = loadSnapshot(bookId).copy(notice = context.getString(R.string.sw_pack_imported, added, updated))
        }
    }

    fun bindVoice(card: UnifiedCharacterCard, engine: String, voiceId: String) {
        val draft = UnifiedCharacterDraft(
            characterKey = card.characterKey,
            name = card.name,
            aliases = card.aliases,
            gender = card.gender,
            permanentAppearance = card.permanentAppearance,
            defaultOutfit = card.defaultOutfit,
            outfitCleared = card.outfitCleared,
            appearanceLocked = card.appearanceLocked,
            referenceIds = card.referenceIds,
            voiceEngine = engine,
            voiceId = voiceId,
            audiobookRoleId = card.audiobookRoleId
        )
        saveCard(draft)
    }

    private fun summaryCacheKey(bookId: Long, key: String, raw: String): String =
        "$bookId:$key:${raw.hashCode()}"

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
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (err: Exception) {
                _state.update { it.copy(error = err.message ?: err.javaClass.simpleName) }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    override fun onCleared() {
        systemTtsSpeaker.stop()
    }
}
