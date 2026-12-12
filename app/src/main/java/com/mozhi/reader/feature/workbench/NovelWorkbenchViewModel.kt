package com.mozhi.reader.feature.workbench

import android.content.Context
import com.mozhi.reader.R
import dagger.hilt.android.qualifiers.ApplicationContext
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.ai.novel.NovelWorkbenchRepository
import com.mozhi.reader.ai.novel.*
import com.mozhi.reader.ai.media.ImagePromptComposer
import com.mozhi.reader.ai.media.ImagePromptFormat
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.core.library.AudiobookRepository
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.retrieval.ReadingScope
import com.mozhi.reader.ai.audiobook.AudiobookRoleExtractor
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.core.speech.TtsVoiceRepository
import com.mozhi.reader.core.speech.SystemTtsSpeaker
import com.mozhi.reader.core.speech.TtsSettingsStore
import com.mozhi.reader.core.speech.SystemTtsVoiceInfo
import com.mozhi.reader.core.speech.TtsEngineMode
import com.mozhi.reader.core.speech.withSystemVoiceId
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class WorkbenchBookState(
    val chapters: List<ChapterEntity> = emptyList(),
    val marks: List<ChapterStageMarkEntity> = emptyList(),
    val characters: List<NovelWorkbenchCharacterEntity> = emptyList(),
    val tasks: List<NovelWorkbenchTaskEntity> = emptyList(),
    val images: List<IllustrationEntity> = emptyList(),
    val roles: List<AudiobookRoleEntity> = emptyList(),
    val stageAssets: List<StageArtAssetEntity> = emptyList(),
    val uses: List<IllustrationUseEntity> = emptyList()
) {
    private val index by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        WorkbenchBookIndex(images, uses, stageAssets, characters, chapters, roles, tasks)
    }

    fun portraitLibrary(characterKey: String): CharacterPortraitLibrary = index.portraitLibrary(characterKey)
    val characterKeysWithPortraits: List<String> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        characters.map { it.characterKey }.filter { portraitLibrary(it).totalCount > 0 }
    }
    val characterKeysWithSavedPortraits: List<String> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        characters.map { it.characterKey }.filter { portraitLibrary(it).saved.isNotEmpty() }
    }
    val unlinkedImages: List<IllustrationEntity> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val linked = (uses.map { it.illustrationId } + stageAssets.map { it.illustrationId }).toSet()
        images.filter { it.id !in linked }
    }
    fun imageFor(id: Long): IllustrationEntity? = index.imagesById[id]
    fun usesFor(imageId: Long): List<IllustrationUseEntity> = index.usesById[imageId].orEmpty()
    fun assetFor(imageId: Long): StageArtAssetEntity? = index.assetsById[imageId]
    fun characterFor(key: String?): NovelWorkbenchCharacterEntity? = key?.let(index.charactersByKey::get)
    fun chapterFor(chapterIndex: Int?): ChapterEntity? =
        chapterIndex?.let { index.chaptersByIndex[it] }
    fun roleFor(id: Long?): AudiobookRoleEntity? = id?.let(index.rolesById::get)
    internal fun prepareForDisplay(): WorkbenchBookState = apply {
        characterKeysWithPortraits
        characterKeysWithSavedPortraits
        unlinkedImages
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class NovelWorkbenchViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val saved: SavedStateHandle,
    library: LibraryRepository,
    database: MoReadDatabase,
    private val illustrations: IllustrationRepository,
    private val settings: ImageApiSettingsStore,
    private val repository: NovelWorkbenchRepository,
    private val audiobookRepository: AudiobookRepository,
    private val voiceRepository: TtsVoiceRepository,
    private val ttsSettings: TtsSettingsStore,
    private val systemSpeaker: SystemTtsSpeaker,
    private val roleExtractor: AudiobookRoleExtractor,
    private val media: AiMediaGenerationService,
    private val promptComposer: ImagePromptComposer
) : ViewModel() {
    val books = library.observeBooks().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val selectedBook = saved.getStateFlow<Long?>("workbenchBook", null)
    val tab = saved.getStateFlow("workbenchTab", 0)
    private val _rangeOverride = MutableStateFlow<Triple<Long, Int, Int>?>(null)
    private val _readBounded = MutableStateFlow(true)
    val readBounded = _readBounded.asStateFlow()
    val busy = MutableStateFlow(false)
    private val _paused = MutableStateFlow(false)
    val paused = _paused.asStateFlow()
    val error = MutableStateFlow<String?>(null)
    val notice = MutableStateFlow<String?>(null)
    val dispatch = settings.generationDispatchSettings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000),
        com.mozhi.reader.core.media.ImageGenerationDispatchSettings())
    val cloudVoices = voiceRepository.voices.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val localVoiceState = MutableStateFlow<List<SystemTtsVoiceInfo>>(emptyList())
    val voiceOptions = combine(cloudVoices, localVoiceState, ttsSettings.settings) { cloud, local, config ->
        if (config.engineMode == TtsEngineMode.SYSTEM) local.map {
            TtsVoiceEntity(voiceId = it.id, displayName = it.name, tags = it.description, providerHint = "SYSTEM")
        } else cloud.filter { it.providerHint != "SYSTEM" }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val _voiceSuggestions = MutableStateFlow<Map<String, AudiobookRoleEntity>>(emptyMap())
    val voiceSuggestions = _voiceSuggestions.asStateFlow()
    val previewPath = MutableStateFlow<String?>(null)
    val generationPlan = MutableStateFlow<List<GenerationPlanItem>>(emptyList())
    val promptSuggestion = MutableStateFlow<Pair<Int, String>?>(null)
    val presets = settings.presets.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val creativeTemplates = database.imageConsistencyDao().observeTemplates().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val categoryModels = settings.snapshot.map { it.categoryModels }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.mozhi.reader.core.media.ImageCategoryModels())
    val imageConfig = settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.mozhi.reader.core.media.ImageApiSettings())
    private val historyPages = MutableStateFlow(0)
    val history = combine(selectedBook, historyPages) { id, pages -> id to pages }.flatMapLatest { (id, pages) ->
        if (id == null || pages == 0) flowOf(emptyList()) else combine(
            (0 until pages).map { page -> repository.dao.observeHistory(id, 30, page * 30) }
        ) { loaded -> loaded.flatMap { it }.distinctBy { it.id } }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val detailTask = MutableStateFlow<String?>(null)
    fun retainTaskDetails(id: String?) { detailTask.value = id }
    val allTasks = combine(selectedBook, detailTask) { book, task -> book to task }
        .flatMapLatest { (id, task) -> if (id == null) flowOf(emptyList()) else repository.dao.observeSummaryTasks(id, task) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val taskCounts = selectedBook.flatMapLatest { id -> if (id == null) flowOf(emptyList()) else repository.dao.observeCounts(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val state = selectedBook.flatMapLatest { id ->
        if (id == null) flowOf(WorkbenchBookState()) else combine(
            library.observeChapters(id), database.novelStageDao().observeMarks(id), repository.dao.observeCharacters(id),
            repository.dao.observeActiveTasks(id), combine(illustrations.observeForBook(id), audiobookRepository.observeRoles(id)) { images, roles -> images to roles }
        ) { chapters, marks, people, tasks, assets -> WorkbenchBookState(chapters, marks, people, tasks, assets.first, assets.second) }
            .combine(database.novelStageDao().observeAssets(id)) { state, assets -> state.copy(stageAssets = assets) }
            .combine(database.workbenchRefinementDao().observeUses(id)) { state, uses -> state.copy(uses = uses) }
    }.map { it.prepareForDisplay() }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), WorkbenchBookState())
    val chapterRange = combine(books, selectedBook, state, _rangeOverride) { bookList, id, bookState, override ->
        val first = bookState.chapters.firstOrNull()?.chapterIndex ?: 0
        val last = bookState.chapters.lastOrNull()?.chapterIndex ?: 0
        val book = bookList.firstOrNull { it.id == id }
        val raw = if (override != null && override.first == id) override.second to override.third
        else (book?.lastReadChapterIndex?.coerceIn(first, last) ?: first) to
            (book?.maxReachedChapterIndex?.coerceIn(first, last) ?: last)
        val start = raw.first.coerceIn(first, last)
        val end = raw.second.coerceIn(start, last)
        start to end
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0 to 0)

    init {
        viewModelScope.launch {
            books.collect { list ->
                if (list.isNotEmpty() && list.none { it.id == selectedBook.value }) selectBook(list.maxBy { it.lastReadAt }.id)
                if (list.isEmpty() && selectedBook.value != null) saved["workbenchBook"] = null
            }
        }
        viewModelScope.launch {
            selectedBook.filterNotNull().distinctUntilChanged().collect { id ->
                _paused.value = repository.isPaused(id)
            }
        }
    }

    private var localVoicesLoading = false

    /** TTS 绑定引擎要走主线程；只在用户真正打开音色选择器时做，避免拖慢工作台首帧。 */
    fun loadLocalVoices() {
        if (localVoicesLoading || localVoiceState.value.isNotEmpty()) return
        localVoicesLoading = true
        viewModelScope.launch {
            localVoiceState.value = runCatching {
                systemSpeaker.voices(ttsSettings.current().systemEnginePackage)
            }.getOrDefault(emptyList())
            localVoicesLoading = false
        }
    }

    fun selectBook(id: Long) {
        _voiceSuggestions.value = emptyMap()
        historyPages.value = 0
        generationPlan.value = emptyList()
        _rangeOverride.value = null
        saved["workbenchBook"] = id
        action { repository.importCharacters(id); repository.backfillUses(id) }
    }
    fun selectTab(index: Int) { saved["workbenchTab"] = index }
    fun updateRange(start: Int, end: Int, bounded: Boolean) {
        selectedBook.value?.let { _rangeOverride.value = Triple(it, start, end) }
        _readBounded.value = bounded
    }
    fun plan(start: Int, end: Int, readBounded: Boolean, withArt: Boolean, onDone: () -> Unit = {}) = action {
        val id = selectedBook.value ?: return@action
        val result = repository.planChapterBatch(id, start, end, readBounded, prepareArt = withArt)
        if (withArt && result.adoptedChapters.isNotEmpty()) {
            val tasks = repository.proposeAdoptedArt(id, result.adoptedChapters, readBounded)
            generationPlan.value = repository.drafts(tasks)
        }
        notice.value = buildString {
            append(context.getString(R.string.wb_chapter_plan_result, result.queued, result.upgraded,
                result.existing, result.adoptedChapters.size, result.outsideScope))
            if (withArt) append(context.getString(R.string.wb_plan_art_pending))
            if (result.unknown > 0) append(context.getString(R.string.wb_plan_unknown, result.unknown))
            if (result.runnable > 0 && repository.isPaused(id)) append(context.getString(R.string.wb_plan_still_paused))
        }
        onDone()
    }
    fun art(start: Int, end: Int, characterKey: String? = null) = action {
        val id = selectedBook.value ?: return@action
        val tasks = repository.proposeArt(id, start, end, characterKey, force = characterKey != null)
        generationPlan.value = repository.drafts(tasks)
        if (tasks.isEmpty()) error(context.getString(R.string.wb_no_plan))
    }
    fun organizeChapter(chapter: Int, force: Boolean) = action {
        val id = selectedBook.value ?: return@action
        val added = repository.planChapters(id, chapter, chapter, readBounded = false, force = force)
        if (added == 0) error(context.getString(R.string.wb_chapter_already_queued))
        notice.value = context.getString(if (repository.isPaused(id)) R.string.wb_plan_still_paused else R.string.wb_plan_started)
    }
    fun renameImage(image: IllustrationEntity, name: String, onDone: () -> Unit) = action {
        if (selectedBook.value != image.bookId) return@action
        repository.renameImage(image.bookId, image.id, name); onDone()
    }
    fun saveChapterCandidate(expected: NovelWorkbenchTaskEntity, result: com.mozhi.reader.core.novel.NovelMarkResult, onDone: () -> Unit) = action {
        repository.saveChapterCandidate(expected, result); onDone()
    }
    fun saveChapterResult(expected: ChapterStageMarkEntity, result: com.mozhi.reader.core.novel.NovelMarkResult, onDone: () -> Unit) = action {
        repository.saveChapterResult(expected, result); onDone()
    }
    suspend fun chapterParagraphs(bookId: Long, chapterIndex: Int) = repository.chapterParagraphs(bookId, chapterIndex)
    suspend fun selectedChapterParagraphs(chapterIndex: Int) = selectedBook.value?.let { repository.chapterParagraphs(it, chapterIndex) }.orEmpty()
    fun editRegenerate(imageId: Long) = action { generationPlan.value = repository.drafts(listOf(repository.regenerate(imageId))) }
    fun editTask(task: NovelWorkbenchTaskEntity) = action {
        generationPlan.value = repository.drafts(listOf(task.forCurrentScheme()))
    }
    suspend fun generationChannel(presetId: String?) = repository.generationChannel(presetId)
    fun updateDraft(index: Int, draft: GenerationDraft) { generationPlan.update { it.mapIndexed { i, item -> if (i == index) item.copy(draft = draft) else item } } }
    fun closeGeneration() { generationPlan.value = emptyList(); promptSuggestion.value = null }
    fun submitGeneration(onDone: () -> Unit = {}) = action {
        // Clicking Start authorizes this manual batch; background automation keeps its own billing policy.
        repository.submit(generationPlan.value, billingConfirmed = true)
        closeGeneration()
        onDone()
    }
    internal fun applyGenerationScheme(index: Int, choice: com.mozhi.reader.feature.illustration.ImageSchemeSelection) = action {
        val item = generationPlan.value.getOrNull(index) ?: return@action
        val purpose = com.mozhi.reader.core.media.ImagePurpose.fromTask(item.task.kind)
        repository.generationChannel(choice.modelPresetId) ?: error(context.getString(R.string.wb_channel_missing))
        if (choice.saveCategoryDefault) settings.setCategoryModel(com.mozhi.reader.core.media.ImageModelCategory.forPurpose(purpose), choice.modelPresetId)
        if (choice.saveBookStyleDefault) repository.saveCreativeDefault(item.task.bookId, purpose, choice.style)
        if (choice.saveGlobalStyleDefault) repository.saveCreativeDefault(null, purpose, choice.style)
        updateDraft(index, item.draft.copy(presetId = choice.modelPresetId, creativeStyle = choice.style,
            positive = if (choice.replaceEditedPrompt) listOf(choice.style.natural, choice.style.fixedPositive, item.task.prompt)
                .filter(String::isNotBlank).joinToString(", ") else item.draft.positive,
            negative = if (choice.replaceEditedPrompt) choice.style.negative else item.draft.negative))
    }
    fun saveGenerationDefault(index: Int, forBook: Boolean) = action {
        val item = generationPlan.value.getOrNull(index) ?: return@action
        repository.saveDefault(item.task.bookId, if (forBook) "BOOK" else item.task.kind, item.draft)
    }
    fun adjustPrompt(index: Int, advice: String = "") = action {
        val item = generationPlan.value.getOrNull(index) ?: return@action
        val service = item.draft.presetId?.let { settings.settingsForPreset(it) } ?: settings.current()
        val cfg = service.copy(promptAssistant = item.draft.creativeStyle?.conversionInstruction.orEmpty(),
            systemPrompt = item.draft.creativeStyle?.legacySystemInstruction.orEmpty())
        val format = if (com.mozhi.reader.core.media.isNovelAiDialectModel(cfg.model)) ImagePromptFormat.NOVELAI_DANBOORU else ImagePromptFormat.NATURAL_LANGUAGE
        promptSuggestion.value = index to if (advice.isBlank()) {
            promptComposer.compose(item.draft.positive, format, planSettings = cfg)
        } else promptComposer.revise(item.draft.positive, advice, planSettings = cfg)
    }
    fun acceptPromptSuggestion() {
        promptSuggestion.value?.let { (index, prompt) -> generationPlan.value.getOrNull(index)?.let { updateDraft(index, it.draft.copy(positive = prompt)) } }
        promptSuggestion.value = null
    }
    fun loadHistory() { historyPages.value += 1 }
    fun hideHistory() { historyPages.value = 0 }
    fun clearHistory() = action { selectedBook.value?.let { repository.clearHistory(it) } }
    fun linkImage(imageId: Long, chapter: Int) = action { repository.linkImage(imageId, chapter) }
    fun linkImageAt(imageId: Long, chapter: Int?, offset: Int, purpose: String) = action {
        repository.linkImageAt(imageId, chapter, offset, purpose)
    }
    fun deleteImage(image: IllustrationEntity) = action { repository.deleteImage(image) }
    fun switchCharacterPortrait(characterKey: String, illustrationId: Long, onSwitched: () -> Unit = {}) = action {
        selectedBook.value?.let {
            repository.switchCharacterPortrait(it, characterKey, illustrationId)
            onSwitched()
        }
    }
    fun unlink(use: IllustrationUseEntity) = action { repository.unlink(use) }
    fun saveCharacter(person: NovelWorkbenchCharacterEntity, generate: Boolean = false) = action {
        repository.confirmCharacter(person)
        if (generate && person.appearance.isNotBlank()) generationPlan.value = repository.drafts(repository.proposeArt(person.bookId,
            person.sinceChapter, person.sinceChapter, person.characterKey, force = true))
    }
    fun suggestVoice(person: NovelWorkbenchCharacterEntity) = action {
        if (person.voiceLocked) return@action
        val role = person.roleId?.let { audiobookRepository.getRoles(person.bookId).firstOrNull { role -> role.id == it } }
            ?: return@action
        val suggestion = roleExtractor.assignVoices(listOf(role)).firstOrNull() ?: error(context.getString(R.string.wb_voice_missing))
        if (selectedBook.value == person.bookId) _voiceSuggestions.update { it + (person.characterKey to suggestion) }
    }
    fun bindVoice(person: NovelWorkbenchCharacterEntity, voice: TtsVoiceEntity) = action {
        if (person.voiceLocked) return@action
        val role = audiobookRepository.getRoles(person.bookId).firstOrNull { it.id == person.roleId } ?: return@action
        audiobookRepository.updateCasting(listOf(role.copy(
            engine = if (voice.providerHint == "SYSTEM") "SYSTEM" else "AI", voiceId = voice.voiceId
        )))
        _voiceSuggestions.update { it - person.characterKey }
    }
    fun acceptVoiceSuggestion(person: NovelWorkbenchCharacterEntity) = action {
        val suggestion = voiceSuggestions.value[person.characterKey] ?: return@action
        if (person.voiceLocked) return@action
        if (suggestion.bookId != person.bookId || suggestion.id != person.roleId) return@action
        audiobookRepository.updateCasting(listOf(suggestion))
        _voiceSuggestions.update { it - person.characterKey }
    }
    fun previewVoice(person: NovelWorkbenchCharacterEntity, voice: TtsVoiceEntity) = action {
        if (voice.providerHint == "SYSTEM") {
            check(systemSpeaker.speak(context.getString(R.string.wb_voice_sample),
                ttsSettings.current().withSystemVoiceId(voice.voiceId))) { context.getString(R.string.wb_voice_unavailable) }
        } else {
            previewPath.value = media.synthesizeSpeech(person.bookId, context.getString(R.string.wb_voice_sample),
                voiceId = voice.voiceId).path
        }
    }
    fun pause() = action { selectedBook.value?.let { repository.pause(it); _paused.value = true } }
    fun resume() = action { selectedBook.value?.let { repository.resume(it); _paused.value = false } }
    fun retry(id: String? = null) = action { selectedBook.value?.let { repository.retry(it, id) } }
    fun discard(id: String) = action { repository.discard(id) }
    fun adopt(id: String) = action {
        val current = repository.adopt(id)
        if (current?.kind == "MARK" && current.prompt == "PREPARE_ART") {
            generationPlan.value = repository.drafts(repository.proposeArt(current.bookId, current.chapterIndex, current.chapterIndex,
                authorizedScope = ReadingScope.upto(current.chapterIndex, current.scopeEnd)))
        }
    }
    fun reviewAndAdopt(task: NovelWorkbenchTaskEntity, changes: List<ChapterCharacterChange>, onDone: () -> Unit = {}) = action {
        val current = repository.adoptReviewedChapter(ChapterReviewDecision(task, changes)) ?: return@action
        if (current.prompt == "PREPARE_ART") generationPlan.value = repository.drafts(repository.proposeArt(current.bookId,
            current.chapterIndex, current.chapterIndex, authorizedScope = ReadingScope.upto(current.chapterIndex, current.scopeEnd)))
        onDone()
    }
    private fun action(block: suspend () -> Unit) {
        if (busy.value) return
        error.value = null
        notice.value = null
        busy.value = true
        viewModelScope.launch {
            try { block() } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error.value = failure.message.orEmpty() }
            finally { busy.value = false }
        }
    }
}
