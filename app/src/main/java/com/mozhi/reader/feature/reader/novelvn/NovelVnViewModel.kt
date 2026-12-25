package com.mozhi.reader.feature.reader.novelvn

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.ai.novel.NovelMarkOutcome
import com.mozhi.reader.ai.novel.NovelPendingOutfit
import com.mozhi.reader.ai.novel.NovelStageArtRunResult
import com.mozhi.reader.ai.novel.NovelStageRepository
import com.mozhi.reader.ai.novel.NovelStageStatus
import com.mozhi.reader.ai.novel.NovelVnChapterData
import com.mozhi.reader.core.database.entity.ChapterEntity
import com.mozhi.reader.core.datastore.ChineseConversionMode
import com.mozhi.reader.core.datastore.NovelArtMode
import com.mozhi.reader.core.datastore.NovelOutfitPolicy
import com.mozhi.reader.core.datastore.ReaderSettingsRepository
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.core.datastore.chineseConversionModeFor
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.library.*
import com.mozhi.reader.core.database.entity.VnReadingProgressEntity
import com.mozhi.reader.R
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.retrieval.ReadingScope
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.novel.NovelChapterText
import com.mozhi.reader.core.novel.NovelVnBeat
import com.mozhi.reader.core.novel.NovelVnIllustrationReuser
import com.mozhi.reader.core.novel.NovelVnScript
import com.mozhi.reader.core.novel.VnIllustrationAct
import com.mozhi.reader.core.speech.SentenceSegmenter
import com.mozhi.reader.core.text.ChineseTextConverter
import com.mozhi.reader.feature.reader.ReaderLocateRequest
import com.mozhi.reader.ui.requireBookId
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class NovelVnUiState(
    val loading: Boolean = true,
    val failed: Boolean = false,
    val bookTitle: String = "",
    val chapters: List<ChapterEntity> = emptyList(),
    val chapterIndex: Int = 0,
    val chapterTitle: String = "",
    val beats: List<NovelVnBeat> = emptyList(),
    val currentBeatIndex: Int = 0,
    val hasStageMarks: Boolean = false,
    val markingWorking: Boolean = false,
    val artWorking: Boolean = false,
    val handlingOutfitSignature: String? = null,
    val readOnlyPreview: Boolean = false,
    val needsStartChoice: Boolean = false,
    val missingSavedChapter: Boolean = false,
    val positionEstimated: Boolean = false,
    val illustrationActs: List<VnIllustrationAct> = emptyList()
) {
    val currentBeat: NovelVnBeat? get() = beats.getOrNull(currentBeatIndex)
    val atChapterEnd: Boolean get() = beats.isNotEmpty() && currentBeatIndex >= beats.lastIndex
    val hasNextChapter: Boolean get() = !readOnlyPreview && chapterIndex < chapters.lastIndex
    val hasPrevChapter: Boolean get() = !readOnlyPreview && chapterIndex > 0
}

@HiltViewModel
class NovelVnViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val library: LibraryRepository,
    private val settingsRepository: ReaderSettingsRepository,
    private val novelStageRepository: NovelStageRepository,
    private val database: MoReadDatabase,
    private val converter: ChineseTextConverter,
    imageApiSettingsStore: ImageApiSettingsStore
) : ViewModel() {

    val bookId: Long = savedStateHandle.requireBookId()
    private val startChapter: Int = savedStateHandle.get<Int>(ARG_CHAPTER) ?: -1
    private val startOffset: Int = savedStateHandle.get<Int>(ARG_OFFSET) ?: 0
    val isPreview: Boolean = savedStateHandle.get<Boolean>("preview") ?: false
    private var previewChapter = startChapter
    private val progress get() = library.readingProgress
    private var progressSession: ProgressSession? = null
    private var ordinaryStart = 0 to 0
    private var sourceBody = ""
    private var sourceRevision = ""
    private var restoring: VnReadingProgressEntity? = null

    private val mutableState = MutableStateFlow(NovelVnUiState(readOnlyPreview = isPreview))
    val uiState: StateFlow<NovelVnUiState> = mutableState.asStateFlow()

    val stageSettings: StateFlow<StageSettings> = settingsRepository.stageSettings
        .stateIn(viewModelScope, SharingStarted.Eagerly, StageSettings())

    val artBillingSummary: StateFlow<String> = imageApiSettingsStore.settings
        .map { cfg -> if (cfg.configured) "${cfg.model} · ${cfg.billingSummary()}" else "未配置独立生图 API（将使用默认分配）" }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    private val activeChapterFlow = MutableStateFlow(-1)

    val stageStatus: StateFlow<NovelStageStatus?> = activeChapterFlow
        .flatMapLatest { chapter ->
            if (chapter < 0) flowOf(null)
            else novelStageRepository.observeStatus(bookId, chapter, NovelStageRepository.OWNER_VISUAL_NOVEL)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val eventsChannel = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages = eventsChannel.asSharedFlow()

    private var chapterLoadJob: Job? = null
    private var conversionMode: ChineseConversionMode = ChineseConversionMode.OFF

    init {
        viewModelScope.launch {
            runCatching {
                val bookAsync = async { library.getBook(bookId) }
                val chaptersAsync = async { library.getChapters(bookId) }
                val settingsAsync = async { settingsRepository.settings.first() }
                val book = bookAsync.await() ?: error("书籍不存在")
                val chapters = chaptersAsync.await().ifEmpty { error("书籍没有章节") }
                conversionMode = settingsAsync.await().chineseConversionModeFor(bookId)
                ordinaryStart = book.lastReadChapterIndex to book.lastReadCharOffset
                val saved = if (isPreview) null else progress.vn(bookId)
                restoring = saved
                val initialChapter = (if (isPreview) startChapter else saved?.chapterIndex ?: book.lastReadChapterIndex).coerceIn(0, chapters.lastIndex)
                val initialOffset = if (isPreview) startOffset else saved?.charOffset ?: book.lastReadCharOffset
                previewChapter = initialChapter
                mutableState.update {
                    it.copy(
                        bookTitle = book.title,
                        chapters = chapters,
                        chapterIndex = initialChapter
                    )
                }
                if (!isPreview && (saved == null || saved.chapterIndex !in chapters.indices)) {
                    mutableState.update { it.copy(loading = false, needsStartChoice = true, missingSavedChapter = saved != null) }
                } else {
                    if (!isPreview) progressSession = progress.begin(bookId, ReadingProgressType.VisualNovel)
                    openChapter(initialChapter, initialOffset)
                }
            }.onFailure {
                mutableState.update { s -> s.copy(loading = false, failed = true) }
            }
        }
    }

    fun chooseStart(fromOrdinary: Boolean) {
        if (isPreview || !mutableState.value.needsStartChoice) return
        progressSession = progress.begin(bookId, ReadingProgressType.VisualNovel)
        restoring = null
        mutableState.update { it.copy(needsStartChoice = false, missingSavedChapter = false) }
        val (chapter, offset) = if (fromOrdinary) ordinaryStart else 0 to 0
        openChapter(chapter.coerceIn(0, mutableState.value.chapters.lastIndex), offset)
    }

    fun chooseChapterStart(chapter: Int) {
        if (isPreview || !mutableState.value.needsStartChoice || chapter !in mutableState.value.chapters.indices) return
        progressSession = progress.begin(bookId, ReadingProgressType.VisualNovel)
        restoring = null
        mutableState.update { it.copy(needsStartChoice = false, missingSavedChapter = false) }
        openChapter(chapter, 0)
    }

    fun openChapter(chapterIndex: Int, targetOffset: Int = 0) {
        val chapters = mutableState.value.chapters
        if (chapterIndex !in chapters.indices) return
        if (isPreview && chapterIndex != previewChapter) return
        if (!isPreview && progressSession == null) return
        chapterLoadJob?.cancel()
        activeChapterFlow.value = chapterIndex
        if (!isPreview) novelStageRepository.onChapterEntered(bookId, chapterIndex, NovelStageRepository.OWNER_VISUAL_NOVEL)

        chapterLoadJob = viewModelScope.launch {
            val chapter = chapters[chapterIndex]
            mutableState.update {
                it.copy(
                    loading = true,
                    beats = emptyList(),
                    currentBeatIndex = 0,
                    failed = false,
                    chapterIndex = chapterIndex,
                    chapterTitle = chapter.title
                )
            }
            val rawBody = withContext(Dispatchers.IO) {
                runCatching {
                    val text = library.readChapterText(bookId, chapter)
                    if (!isPreview) text else {
                        val book = library.getBook(bookId) ?: error("Book unavailable")
                        val mark = database.novelStageDao().getMark(bookId, chapterIndex)
                            ?.takeIf { it.status == "DONE" && it.sourceRevision == library.bookTextRevision(bookId) }
                        val scope = mark?.let { ReadingScope.upto(chapterIndex, it.scopeEnd) }
                            ?: ReadingScope.uptoProgress(book)
                        scope.readableText(chapterIndex, text)
                    }
                }.getOrNull()
            }
            if (rawBody == null) {
                mutableState.update { it.copy(loading = false, failed = true) }
                return@launch
            }
            sourceBody = rawBody
            sourceRevision = library.bookTextRevision(bookId)
            var restoreOffset = targetOffset
            restoring?.takeIf { it.chapterIndex == chapterIndex }?.let { saved ->
                if (saved.sourceRevision != sourceRevision) {
                    ReaderTextAnchorCodec.decode(saved.anchorJson)?.let { anchor ->
                        val match = ReaderTextAnchors.resolveTextMatch(rawBody, anchor, ChineseConversionMode.OFF, converter)
                        restoreOffset = match?.start ?: (anchor.ratio * rawBody.length).toInt().coerceIn(0, rawBody.length)
                        if (match == null) mutableState.update { it.copy(positionEstimated = true) }
                    }
                }
                restoring = null
            }

            novelStageRepository.observeVnChapterData(bookId, chapterIndex)
                .distinctUntilChanged()
                .collect { vnData ->
                    val compiledBeats = withContext(Dispatchers.Default) {
                        val base = NovelVnScript.compile(
                            chapterIndex = chapterIndex, chapterTitle = chapter.title, body = rawBody,
                            presentation = vnData?.presentation, backgroundPaths = vnData?.backgroundPaths.orEmpty(),
                            spritePaths = vnData?.spritePaths.orEmpty(), cgPath = vnData?.cgPath
                        )
                        val reused = vnData?.reusedIllustrations.orEmpty()
                        NovelVnIllustrationReuser.applyToBeats(base, reused) to NovelVnIllustrationReuser.buildActs(base, reused)
                    }
                    val rawBeats = compiledBeats.first
                    val acts = compiledBeats.second
                    val displayBeats = if (conversionMode == ChineseConversionMode.OFF) rawBeats else withContext(Dispatchers.Default) {
                        rawBeats.map { b -> b.copy(text = convertDisplay(b.text).ifBlank { b.text }) }
                    }
                    mutableState.update { state ->
                        val prevOffset = if (state.chapterIndex == chapterIndex && state.beats.isNotEmpty()) state.currentBeat?.charStart ?: restoreOffset else restoreOffset
                        val nextIdx = NovelVnScript.beatIndexForOffset(displayBeats, prevOffset)
                        state.copy(
                            loading = false, failed = displayBeats.isEmpty(), chapterIndex = chapterIndex,
                            chapterTitle = chapter.title, beats = displayBeats, currentBeatIndex = nextIdx,
                            hasStageMarks = vnData != null, illustrationActs = acts
                        )
                    }
                    flushProgress()
                }
        }
    }

    private fun convertDisplay(text: String): String =
        if (conversionMode == ChineseConversionMode.OFF) text else converter.convert(text, conversionMode)

    fun advance() {
        val state = mutableState.value
        if (state.beats.isEmpty()) return
        if (state.currentBeatIndex < state.beats.lastIndex) {
            setBeatIndex(state.currentBeatIndex + 1)
        } else if (state.hasNextChapter) {
            openChapter(state.chapterIndex + 1, 0)
        }
    }

    fun previous() {
        val state = mutableState.value
        if (state.beats.isEmpty()) return
        if (state.currentBeatIndex > 0) {
            setBeatIndex(state.currentBeatIndex - 1)
        } else if (state.hasPrevChapter) {
            openChapter(state.chapterIndex - 1, 0)
        }
    }

    fun jumpToBeat(index: Int) {
        val state = mutableState.value
        if (index in state.beats.indices) {
            setBeatIndex(index)
        }
    }

    private fun setBeatIndex(index: Int) {
        mutableState.value.beats.getOrNull(index) ?: return
        mutableState.update { it.copy(currentBeatIndex = index) }
        flushProgress()
    }

    fun flushProgress() {
        if (isPreview || mutableState.value.loading || mutableState.value.needsStartChoice) return
        val session = progressSession ?: return
        val state = mutableState.value
        val beat = state.currentBeat ?: return
        val event = progress.event(session)
        val row = VnReadingProgressEntity(bookId, state.chapterIndex, beat.charStart,
            ReaderTextAnchorCodec.encode(ReaderTextAnchors.create(sourceBody, beat.charStart, beat.charEnd, ChineseConversionMode.OFF)),
            sourceRevision, state.currentBeatIndex, System.currentTimeMillis())
        viewModelScope.launch(kotlinx.coroutines.NonCancellable) { runCatching { progress.saveVn(event, row) } }
    }

    fun locateRequest(): ReaderLocateRequest? {
        flushProgress()
        return null
    }

    fun currentSpeakable(): Pair<String, String?>? =
        mutableState.value.currentBeat?.let { b -> b.text.trim().takeIf(String::isNotEmpty)?.to(b.speaker) }

    fun upcomingSpeakables(count: Int = 2): List<Pair<String, String?>> =
        com.mozhi.reader.core.novel.VnAutoAdvancePolicy
            .prefetchIndices(mutableState.value.currentBeatIndex, mutableState.value.beats.size, count)
            .mapNotNull { idx ->
                mutableState.value.beats.getOrNull(idx)?.let { b -> b.text.trim().takeIf(String::isNotEmpty)?.to(b.speaker) }
            }

    fun retryMark() {
        if (isPreview) return
        val chapter = mutableState.value.chapterIndex
        if (mutableState.value.markingWorking) return
        mutableState.update { it.copy(markingWorking = true) }
        viewModelScope.launch {
            try {
                when (val outcome = novelStageRepository.remark(bookId, chapter, NovelStageRepository.OWNER_VISUAL_NOVEL)) {
                    is NovelMarkOutcome.Failed -> eventsChannel.tryEmit("重新整理失败：${outcome.message}")
                    NovelMarkOutcome.Unchanged, is NovelMarkOutcome.Success ->
                        eventsChannel.tryEmit("本章整理与视觉小说素材已刷新")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                eventsChannel.tryEmit("整理失败：${e.message ?: "未知错误"}")
            } finally {
                mutableState.update { it.copy(markingWorking = false) }
            }
        }
    }

    fun refreshArt() {
        if (isPreview) return
        val chapter = mutableState.value.chapterIndex
        if (mutableState.value.artWorking) return
        mutableState.update { it.copy(artWorking = true) }
        viewModelScope.launch {
            try {
                val result: NovelStageArtRunResult =
                    novelStageRepository.refreshArt(bookId, chapter, NovelStageRepository.OWNER_VISUAL_NOVEL)
                val msg = when {
                    result.failures.isNotEmpty() && result.generatedCount == 0 ->
                        "补图失败：${result.failures.first().first}（${result.failures.first().second}）"
                    result.failures.isNotEmpty() ->
                        "补图部分完成（新增 ${result.generatedCount} 张，${result.failures.size} 项失败）"
                    result.generatedCount == 0 -> "当前所需素材已齐，或请检查背景/立绘/CG 开关"
                    else -> "本章已新增 ${result.generatedCount} 张素材"
                }
                eventsChannel.tryEmit(msg)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                eventsChannel.tryEmit("补图失败：${e.message ?: "未知错误"}")
            } finally {
                mutableState.update { it.copy(artWorking = false) }
            }
        }
    }

    fun retrySingleArt(kind: String, name: String, promptOverride: String? = null, sizeOverride: String? = null) {
        if (isPreview) return
        val chapter = mutableState.value.chapterIndex
        if (mutableState.value.artWorking) return
        mutableState.update { it.copy(artWorking = true) }
        viewModelScope.launch {
            try {
                val res = novelStageRepository.retrySingleArt(
                    bookId = bookId,
                    chapterIndex = chapter,
                    kind = kind,
                    name = name,
                    promptOverride = promptOverride,
                    sizeOverride = sizeOverride
                )
                val msg = when {
                    res.failures.isNotEmpty() -> "${res.failures.first().first} 失败：${res.failures.first().second}"
                    res.generatedCount > 0 -> "「$name」已生成"
                    else -> "「$name」未产生新图片"
                }
                eventsChannel.tryEmit(msg)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                eventsChannel.tryEmit("重试失败：${e.message ?: "未知错误"}")
            } finally {
                mutableState.update { it.copy(artWorking = false) }
            }
        }
    }

    fun retryFailedArt() {
        if (isPreview) return
        val chapter = mutableState.value.chapterIndex
        if (mutableState.value.artWorking) return
        mutableState.update { it.copy(artWorking = true) }
        viewModelScope.launch {
            try {
                val res = novelStageRepository.retryFailedArt(bookId, chapter, NovelStageRepository.OWNER_VISUAL_NOVEL)
                val msg = when {
                    res.failures.isNotEmpty() && res.generatedCount == 0 ->
                        "补救失败：${res.failures.first().first}（${res.failures.first().second}）"
                    res.failures.isNotEmpty() ->
                        "部分补救成功（新增 ${res.generatedCount} 张，仍失败 ${res.failures.size} 张）"
                    res.generatedCount > 0 -> "失败素材已补齐（${res.generatedCount} 张）"
                    else -> "当前没有失败的素材"
                }
                eventsChannel.tryEmit(msg)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                eventsChannel.tryEmit("补救失败：${e.message ?: "未知错误"}")
            } finally {
                mutableState.update { it.copy(artWorking = false) }
            }
        }
    }

    fun cancelArt() {
        if (isPreview) return
        novelStageRepository.cancelArt(bookId)
        mutableState.update { it.copy(artWorking = false) }
    }

    fun confirmOutfit(pending: NovelPendingOutfit) {
        if (isPreview) return
        if (mutableState.value.handlingOutfitSignature != null) return
        mutableState.update { it.copy(handlingOutfitSignature = pending.signature) }
        viewModelScope.launch {
            try {
                val res = novelStageRepository.confirmOutfitSprite(bookId, pending)
                if (res.failures.isNotEmpty()) {
                    eventsChannel.tryEmit("生成新服装立绘失败：${res.failures.first().second}")
                } else {
                    eventsChannel.tryEmit("已生成「${pending.characterName}」的新服装立绘")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                eventsChannel.tryEmit("生成失败：${e.message ?: "未知错误"}")
            } finally {
                mutableState.update { it.copy(handlingOutfitSignature = null) }
            }
        }
    }

    fun ignoreOutfit(pending: NovelPendingOutfit) {
        if (isPreview) return
        viewModelScope.launch {
            novelStageRepository.ignoreOutfitChange(bookId, pending)
            eventsChannel.tryEmit("已忽略「${pending.characterName}」本次换装，继续沿用现有立绘")
        }
    }
    fun setOutfitPolicy(policy: NovelOutfitPolicy) { if (!isPreview) updateStageSettings { it.copy(novelOutfitPolicy = policy).normalized() } }
    fun setPreferredOutfit(characterKey: String, signature: String?) { if (!isPreview) viewModelScope.launch { novelStageRepository.setPreferredOutfit(bookId, characterKey, signature) } }

    fun setBackgroundMode(mode: NovelArtMode) {
        if (isPreview) return
        updateStageSettings { it.copy(novelBackgroundMode = mode).normalized() }
        if (mode != NovelArtMode.OFF) refreshArt()
    }

    fun setSpriteMode(mode: NovelArtMode) {
        if (isPreview) return
        updateStageSettings { it.copy(novelSpriteMode = mode).normalized() }
        if (mode != NovelArtMode.OFF) refreshArt()
    }

    fun setCgEnabled(enabled: Boolean) {
        if (isPreview) return
        updateStageSettings { it.copy(novelCg = enabled).normalized() }
        if (enabled) refreshArt()
    }

    fun setMarkingEnabled(enabled: Boolean) {
        if (isPreview) return
        updateStageSettings { it.copy(novelMarking = enabled).normalized() }
        if (enabled) {
            novelStageRepository.onChapterEntered(
                bookId,
                mutableState.value.chapterIndex,
                NovelStageRepository.OWNER_VISUAL_NOVEL
            )
        }
    }

    fun setPregenerateArt(enabled: Boolean) {
        if (isPreview) return
        updateStageSettings { it.copy(novelPregenerateArt = enabled).normalized() }
        if (enabled) refreshArt()
    }

    fun setTypewriterEnabled(enabled: Boolean) {
        updateStageSettings { it.copy(novelTypewriter = enabled) }
    }

    fun setFullscreen(enabled: Boolean) { updateStageSettings { it.copy(novelFullscreen = enabled) } }
    fun setMotion(enabled: Boolean) { updateStageSettings { it.copy(novelMotion = enabled) } }
    fun setEnsemble(enabled: Boolean) { updateStageSettings { it.copy(novelEnsemble = enabled) } }
    fun setTextSize(size: Float) { updateStageSettings { it.copy(novelTextSize = size).normalized() } }
    fun setVoiceFollow(enabled: Boolean) { updateStageSettings { it.copy(novelVoiceFollow = enabled) } }

    fun setTypingSpeed(speed: Float) {
        updateStageSettings { it.copy(typingSpeed = speed).normalized() }
    }

    fun setAutoSpeed(speed: Float) {
        updateStageSettings { it.copy(autoSpeed = speed).normalized() }
    }

    fun startBatchMark(startChapterIndex: Int, endChapterIndex: Int, generateArt: Boolean) {
        if (isPreview) return
        novelStageRepository.startBatchMark(
            bookId,
            startChapterIndex,
            endChapterIndex,
            generateArt,
            NovelStageRepository.OWNER_VISUAL_NOVEL
        )
    }

    fun stopBatchMark() {
        if (isPreview) return
        novelStageRepository.stopBatchMark(bookId)
    }

    private fun updateStageSettings(transform: (StageSettings) -> StageSettings) {
        viewModelScope.launch {
            settingsRepository.updateStageSettings(transform)
        }
    }

    override fun onCleared() {
        flushProgress()
        if (!isPreview) novelStageRepository.stop(bookId, NovelStageRepository.OWNER_VISUAL_NOVEL)
        super.onCleared()
    }

    companion object {
        const val ARG_CHAPTER = "chapter"
        const val ARG_OFFSET = "offset"
    }
}
