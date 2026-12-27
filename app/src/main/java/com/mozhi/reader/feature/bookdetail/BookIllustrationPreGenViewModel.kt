package com.mozhi.reader.feature.bookdetail

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.analyzeRotationCompatibility
import com.mozhi.reader.core.illustration.automation.BookPreGenRunState
import com.mozhi.reader.core.illustration.automation.BookPreGenSessionRegistry
import com.mozhi.reader.core.illustration.automation.ChapterIllustrationLiveProgress
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.IllustrationLiveProgressStore
import com.mozhi.reader.core.illustration.automation.IllustrationPreGenSettingsStore
import com.mozhi.reader.core.illustration.automation.PreGenPacing
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.applyLinkedPresetsForScheme
import com.mozhi.reader.feature.illustrationautomation.AutomationConfigurationIssue
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationScheduler
import com.mozhi.reader.ui.requireBookId
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class BookIllustrationPreGenViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val libraryRepository: LibraryRepository,
    private val illustrationRepository: IllustrationRepository,
    private val automationRepository: IllustrationAutomationRepository,
    private val scheduler: IllustrationAutomationScheduler,
    private val settingsStore: IllustrationPreGenSettingsStore,
    private val imageApiSettingsStore: ImageApiSettingsStore,
    private val illustrationRuntime: NovelAiIllustrationRuntime
) : ViewModel() {
    private val bookId: Long = savedStateHandle.requireBookId()
    private val registry = BookPreGenSessionRegistry.shared
    private val generatedTodayFlow = MutableStateFlow(0)
    private val submittingFlow = MutableStateFlow(false)
    private val artPresetsFlow = MutableStateFlow(BookPreGenLocalPresetsSnapshot())
    private var latestTasks: List<IllustrationAutomationTask> = emptyList()
    private var latestIllustratedChapters: Set<Int> = emptySet()
    private val eventChannel = Channel<BookPreGenEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    private val artConfigFlow = combine(
        imageApiSettingsStore.snapshot,
        imageApiSettingsStore.generationDispatchSettings,
        artPresetsFlow
    ) { imageSnap, dispatch, localPresets ->
        val presets = imageSnap.presets
        val activePreset = presets.firstOrNull { it.id == imageSnap.settings.activePresetId }
        val compat = analyzeRotationCompatibility(imageSnap.settings, presets, dispatch)
        BookPreGenArtConfig(
            schemes = presets.map { p ->
                PreGenSchemeOption(
                    id = p.id,
                    name = p.name,
                    model = p.profile.model,
                    inRotationPool = dispatch.enabled && (p.id in dispatch.presetIds || p.id == activePreset?.id)
                )
            },
            activeSchemeId = activePreset?.id,
            activeSchemeName = activePreset?.name ?: imageSnap.settings.model,
            rotationEnabled = dispatch.enabled && compat.compatibleCount >= 2,
            rotationSchemeCount = if (dispatch.enabled) compat.compatibleCount else 0,
            stPresets = localPresets.stPresets,
            activeStPresetId = localPresets.activeStId,
            activeStPresetName = localPresets.activeStName,
            styles = localPresets.styles,
            activeStyleId = localPresets.activeStyleId,
            activeStyleName = localPresets.activeStyleName
        )
    }

    private val bookMetaFlow = combine(
        libraryRepository.observeBook(bookId),
        libraryRepository.observeChapters(bookId),
        illustrationRepository.observeForBook(bookId)
    ) { book, chapters, illustrations ->
        val titles = chapters.associate { it.chapterIndex to it.title }
        val currentIdx = (book?.lastReadChapterIndex ?: 0).coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
        val illustratedSet = illustrations.mapNotNull { it.chapterIndex }.toSet()
        latestIllustratedChapters = illustratedSet
        BookPreGenMeta(
            title = book?.title.orEmpty(),
            totalChapters = chapters.size,
            currentChapterIndex = currentIdx,
            currentChapterTitle = titles[currentIdx].orEmpty(),
            chapterTitles = titles,
            illustratedChapterCount = illustratedSet.size
        )
    }

    private val runtimeFlow = combine(
        automationRepository.observeTasks(bookId),
        IllustrationLiveProgressStore.state,
        registry.state,
        generatedTodayFlow,
        submittingFlow
    ) { tasks, liveMap, runMap, todayCount, submitting ->
        latestTasks = tasks
        BookPreGenRuntimeSnapshot(tasks, liveMap, runMap[bookId], todayCount, submitting)
    }

    val uiState: StateFlow<BookIllustrationPreGenUiState> = combine(
        bookMetaFlow,
        settingsStore.settingsFlow,
        runtimeFlow,
        artConfigFlow
    ) { meta, settings, runtime, artConfig ->
        val activeTasks = runtime.tasks.filter {
            it.status in RUNNING_OR_QUEUED_STATUSES ||
                runtime.liveMap.containsKey(bookId to it.chapterIndex)
        }.sortedWith(
            compareBy<IllustrationAutomationTask> { task ->
                when (task.status) {
                    IllustrationAutomationTask.Status.GENERATING -> 0
                    IllustrationAutomationTask.Status.ANALYZING -> 1
                    IllustrationAutomationTask.Status.PLANNED -> 2
                    else -> 3
                }
            }.thenBy { it.chapterIndex }
        )
        val leadTask = activeTasks.firstOrNull()
        val live = leadTask?.let { runtime.liveMap[bookId to it.chapterIndex] }
        val runState = runtime.runState
        val isRunning = activeTasks.isNotEmpty() || runState?.active == true
        val progressFraction = computeActiveFraction(leadTask, live)
        val effectiveSettings = if (runState?.active == true) {
            settings.copy(
                pacing = runState.pacing,
                dailyImageLimit = runState.dailyImageLimit,
                circuitBreakerEnabled = runState.circuitBreakerEnabled
            )
        } else {
            settings
        }
        BookIllustrationPreGenUiState(
            bookId = bookId,
            bookTitle = meta.title,
            totalChapters = meta.totalChapters,
            currentChapterIndex = meta.currentChapterIndex,
            currentChapterTitle = meta.currentChapterTitle,
            chapterTitles = meta.chapterTitles,
            illustratedChapterCount = meta.illustratedChapterCount,
            settings = effectiveSettings,
            generatedToday = runtime.generatedToday,
            isRunning = isRunning,
            activeChapterIndex = leadTask?.chapterIndex,
            activeChapterTitle = leadTask?.let { meta.chapterTitles[it.chapterIndex].orEmpty() }.orEmpty(),
            activeChapterIsDrawing = leadTask?.status == IllustrationAutomationTask.Status.GENERATING ||
                live != null && live.totalImages > 0,
            activeProgressFraction = progressFraction,
            remainingChapters = activeTasks.size,
            stopReason = runState?.stopReason,
            stopError = runState?.lastError.orEmpty(),
            isSubmitting = runtime.submitting,
            availableSchemes = artConfig.schemes,
            activeSchemeId = artConfig.activeSchemeId,
            activeSchemeName = artConfig.activeSchemeName,
            rotationEnabled = artConfig.rotationEnabled,
            rotationSchemeCount = artConfig.rotationSchemeCount,
            availableStPresets = artConfig.stPresets,
            activeStPresetId = artConfig.activeStPresetId,
            activeStPresetName = artConfig.activeStPresetName,
            availableStyles = artConfig.styles,
            activeStyleId = artConfig.activeStyleId,
            activeStyleName = artConfig.activeStyleName
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = BookIllustrationPreGenUiState(bookId = bookId)
        )

    init {
        refreshDailyUsage()
        refreshArtPresets()
        viewModelScope.launch {
            combine(
                automationRepository.observeTasks(bookId),
                illustrationRepository.observeForBook(bookId)
            ) { _, _ -> Unit }.collect {
                refreshDailyUsage()
            }
        }
    }

    fun refreshArtPresets() {
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                val stFile = runCatching { illustrationRuntime.stDirectorPresets.load() }.getOrNull()
                val activeStName = stFile?.activePresetId?.let { id ->
                    stFile.presets.firstOrNull { it.id == id }?.name
                }.orEmpty()
                val styleState = runCatching { illustrationRuntime.stylePresets.load() }.getOrNull()
                val activeStyle = styleState?.activeStyleForBook(bookId)
                BookPreGenLocalPresetsSnapshot(
                    stPresets = stFile?.presets.orEmpty().map { PreGenStPresetOption(it.id, it.name) },
                    activeStId = stFile?.activePresetId,
                    activeStName = activeStName,
                    styles = styleState?.presets.orEmpty().map { PreGenStyleOption(it.id, it.name, it.note) },
                    activeStyleId = activeStyle?.id,
                    activeStyleName = activeStyle?.name.orEmpty()
                )
            }
            artPresetsFlow.value = snapshot
        }
    }

    fun selectImageScheme(presetId: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val applied = runCatching { imageApiSettingsStore.applyPreset(presetId) }.getOrNull()
                if (applied != null) {
                    applyLinkedPresetsForScheme(
                        preset = applied,
                        styleStore = illustrationRuntime.stylePresets,
                        stDirectorStore = illustrationRuntime.stDirectorPresets,
                        directorStore = illustrationRuntime.directorPresets,
                        bookId = bookId
                    )
                }
            }
            refreshArtPresets()
        }
    }

    fun selectDirectorPreset(stPresetId: String?) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { illustrationRuntime.stDirectorPresets.setActivePreset(stPresetId) }
            }
            refreshArtPresets()
        }
    }

    fun selectStylePreset(styleId: String?) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    val store = illustrationRuntime.stylePresets
                    if (styleId == null) {
                        if (bookId > 0L) store.clearBookStyle(bookId)
                        if (store.globalStyleId() != null) store.setGlobalStyle(null)
                    } else if (bookId > 0L) {
                        store.setBookStyle(bookId, styleId)
                    } else {
                        store.setGlobalStyle(styleId)
                    }
                }
            }
            refreshArtPresets()
        }
    }

    fun setRetryUnfinishedEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setRetryUnfinishedEnabled(enabled) }
    }

    fun refreshDailyUsage() {
        viewModelScope.launch {
            val count = withContext(Dispatchers.IO) {
                runCatching { automationRepository.generatedToday(bookId, LocalDate.now().toString()) }
                    .getOrDefault(0)
            }
            generatedTodayFlow.value = count
        }
    }

    fun setChapterCount(count: Int) {
        viewModelScope.launch { settingsStore.setChapterCount(count) }
    }

    fun setPacing(pacing: PreGenPacing) {
        viewModelScope.launch { settingsStore.setPacing(pacing) }
    }

    fun setDailyImageLimit(limit: Int) {
        viewModelScope.launch { settingsStore.setDailyImageLimit(limit) }
    }

    fun setCircuitBreakerEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setCircuitBreakerEnabled(enabled) }
    }

    fun dismissStopNotice() {
        registry.clearNotice(bookId)
    }

    fun startPreGen(startChapterIndex: Int, chapterCount: Int) {
        if (submittingFlow.value) return
        val snapshot = uiState.value
        val resolvedCount = snapshot.resolvedChapterCount(startChapterIndex, chapterCount)
        if (resolvedCount <= 0) {
            eventChannel.trySend(BookPreGenEvent.ShowMessageRes(R.string.v13911_pregen_none_enqueued_toast))
            return
        }
        val safeStart = startChapterIndex.coerceIn(0, (snapshot.totalChapters - 1).coerceAtLeast(0))
        submittingFlow.value = true
        viewModelScope.launch {
            try {
                val settings = settingsStore.current()
                registry.start(
                    bookId = bookId,
                    pacing = settings.pacing,
                    dailyImageLimit = settings.dailyImageLimit,
                    circuitBreakerEnabled = settings.circuitBreakerEnabled,
                    targetChapters = resolvedCount,
                    startChapterIndex = safeStart
                )
                val result = withContext(Dispatchers.IO) {
                    scheduler.enqueueChapterBatch(
                        bookId = bookId,
                        startChapterIndex = safeStart,
                        chapterCount = resolvedCount,
                        allowAutoImmersive = true,
                        allPregenerate = true,
                        includeHistoricalUnfinished = settings.retryUnfinishedEnabled
                    )
                }
                val issue = result.issue
                when {
                    issue != null -> {
                        registry.clear(bookId)
                        eventChannel.trySend(BookPreGenEvent.ShowMessageRes(issueMessageRes(issue)))
                    }
                    result.queuedCount <= 0 -> {
                        registry.finishIfActive(bookId)
                        eventChannel.trySend(BookPreGenEvent.ShowMessageRes(R.string.v13911_pregen_none_enqueued_toast))
                    }
                    else -> {
                        eventChannel.trySend(
                            BookPreGenEvent.ShowMessageRes(R.string.v13911_pregen_enqueued_toast, result.queuedCount)
                        )
                    }
                }
                refreshDailyUsage()
            } finally {
                submittingFlow.value = false
            }
        }
    }

    fun stopPreGen() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { scheduler.cancelAll(bookId) }
            registry.clear(bookId)
            refreshDailyUsage()
            eventChannel.trySend(BookPreGenEvent.ShowMessageRes(R.string.v13911_pregen_stopped_toast))
        }
    }

    fun resumeAfterStop() {
        val snapshot = uiState.value
        val (nextStart, nextCount) = resolvePreGenResumeRange(
            lastRun = registry.stateFor(bookId),
            tasks = latestTasks,
            illustratedChapters = latestIllustratedChapters,
            currentChapterIndex = snapshot.currentChapterIndex,
            defaultChapterCount = snapshot.settings.chapterCount,
            totalChapters = snapshot.totalChapters
        )
        startPreGen(nextStart, nextCount)
    }

    private fun computeActiveFraction(
        leadTask: IllustrationAutomationTask?,
        live: ChapterIllustrationLiveProgress?
    ): Float? {
        if (leadTask == null) return null
        val total = maxOf(live?.totalImages ?: 0, leadTask.expectedImages)
        val completed = maxOf(live?.completedImages ?: 0, leadTask.generatedImages)
        return if (total > 0) (completed.toFloat() / total.toFloat()).coerceIn(0f, 1f) else null
    }

    @StringRes
    private fun issueMessageRes(issue: AutomationConfigurationIssue): Int = when (issue) {
        AutomationConfigurationIssue.NO_ACTIVE_SCHEME -> R.string.v13911_pregen_issue_no_scheme
        AutomationConfigurationIssue.MISSING_CREDENTIAL -> R.string.v13911_pregen_issue_missing_key
        AutomationConfigurationIssue.NO_NOVELAI_CONFIGURATION,
        AutomationConfigurationIssue.INVALID_CONFIGURATION -> R.string.v13911_pregen_issue_invalid
    }

    private data class BookPreGenMeta(
        val title: String,
        val totalChapters: Int,
        val currentChapterIndex: Int,
        val currentChapterTitle: String,
        val chapterTitles: Map<Int, String>,
        val illustratedChapterCount: Int
    )

    private data class BookPreGenRuntimeSnapshot(
        val tasks: List<IllustrationAutomationTask>,
        val liveMap: Map<Pair<Long, Int>, ChapterIllustrationLiveProgress>,
        val runState: BookPreGenRunState?,
        val generatedToday: Int,
        val submitting: Boolean
    )

    private data class BookPreGenLocalPresetsSnapshot(
        val stPresets: List<PreGenStPresetOption> = emptyList(),
        val activeStId: String? = null,
        val activeStName: String = "",
        val styles: List<PreGenStyleOption> = emptyList(),
        val activeStyleId: String? = null,
        val activeStyleName: String = ""
    )

    private data class BookPreGenArtConfig(
        val schemes: List<PreGenSchemeOption> = emptyList(),
        val activeSchemeId: String? = null,
        val activeSchemeName: String = "",
        val rotationEnabled: Boolean = false,
        val rotationSchemeCount: Int = 0,
        val stPresets: List<PreGenStPresetOption> = emptyList(),
        val activeStPresetId: String? = null,
        val activeStPresetName: String = "",
        val styles: List<PreGenStyleOption> = emptyList(),
        val activeStyleId: String? = null,
        val activeStyleName: String = ""
    )

    private companion object {
        val RUNNING_OR_QUEUED_STATUSES = setOf(
            IllustrationAutomationTask.Status.QUEUED,
            IllustrationAutomationTask.Status.ANALYZING,
            IllustrationAutomationTask.Status.GENERATING
        )
    }
}
