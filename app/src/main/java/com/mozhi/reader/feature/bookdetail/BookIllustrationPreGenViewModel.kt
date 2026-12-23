package com.mozhi.reader.feature.bookdetail

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.BookPreGenRunState
import com.mozhi.reader.core.illustration.automation.BookPreGenSessionRegistry
import com.mozhi.reader.core.illustration.automation.ChapterIllustrationLiveProgress
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.IllustrationLiveProgressStore
import com.mozhi.reader.core.illustration.automation.IllustrationPreGenSettings
import com.mozhi.reader.core.illustration.automation.IllustrationPreGenSettingsStore
import com.mozhi.reader.core.illustration.automation.PreGenPacing
import com.mozhi.reader.core.illustration.automation.PreGenStopReason
import com.mozhi.reader.core.illustration.automation.isResumable
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.LibraryRepository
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

/** UI state rendered by [BookIllustrationPreGenCard] and [BookIllustrationPreGenSheet]. */
data class BookIllustrationPreGenUiState(
    val bookId: Long = 0L,
    val bookTitle: String = "",
    val totalChapters: Int = 0,
    val currentChapterIndex: Int = 0,
    val currentChapterTitle: String = "",
    val chapterTitles: Map<Int, String> = emptyMap(),
    val illustratedChapterCount: Int = 0,
    val settings: IllustrationPreGenSettings = IllustrationPreGenSettings(),
    val generatedToday: Int = 0,
    val isRunning: Boolean = false,
    val activeChapterIndex: Int? = null,
    val activeChapterTitle: String = "",
    val activeChapterIsDrawing: Boolean = false,
    val activeProgressFraction: Float? = null,
    val remainingChapters: Int = 0,
    val stopReason: PreGenStopReason? = null,
    val stopError: String = "",
    val isSubmitting: Boolean = false
) {
    val activeDailyLimit: Int
        get() = settings.dailyImageLimit

    fun resolvedChapterCount(startChapterIndex: Int, requestedCount: Int): Int {
        if (totalChapters <= 0) return 0
        val safeStart = startChapterIndex.coerceIn(0, totalChapters - 1)
        val available = (totalChapters - safeStart).coerceAtLeast(0)
        return if (requestedCount == IllustrationPreGenSettings.REMAINING_BOOK) available
        else requestedCount.coerceIn(1, available.coerceAtLeast(1))
    }

    fun rangeEndChapterIndex(startChapterIndex: Int, requestedCount: Int): Int {
        if (totalChapters <= 0) return 0
        val safeStart = startChapterIndex.coerceIn(0, totalChapters - 1)
        val count = resolvedChapterCount(safeStart, requestedCount)
        return (safeStart + count - 1).coerceIn(safeStart, totalChapters - 1)
    }
}

sealed interface BookPreGenEvent {
    data class ShowMessageRes(@StringRes val resId: Int, val arg: Int? = null) : BookPreGenEvent
}

@HiltViewModel
class BookIllustrationPreGenViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val libraryRepository: LibraryRepository,
    private val illustrationRepository: IllustrationRepository,
    private val automationRepository: IllustrationAutomationRepository,
    private val scheduler: IllustrationAutomationScheduler,
    private val settingsStore: IllustrationPreGenSettingsStore
) : ViewModel() {
    private val bookId: Long = savedStateHandle.requireBookId()
    private val registry = BookPreGenSessionRegistry.shared
    private val generatedTodayFlow = MutableStateFlow(0)
    private val submittingFlow = MutableStateFlow(false)
    private var latestTasks: List<IllustrationAutomationTask> = emptyList()
    private var latestIllustratedChapters: Set<Int> = emptySet()
    private val eventChannel = Channel<BookPreGenEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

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
        runtimeFlow
    ) { meta, settings, runtime ->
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
            isSubmitting = runtime.submitting
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = BookIllustrationPreGenUiState(bookId = bookId)
        )

    init {
        refreshDailyUsage()
        viewModelScope.launch {
            combine(
                automationRepository.observeTasks(bookId),
                illustrationRepository.observeForBook(bookId)
            ) { _, _ -> Unit }.collect {
                refreshDailyUsage()
            }
        }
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
                        allPregenerate = true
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

    private companion object {
        val RUNNING_OR_QUEUED_STATUSES = setOf(
            IllustrationAutomationTask.Status.QUEUED,
            IllustrationAutomationTask.Status.ANALYZING,
            IllustrationAutomationTask.Status.GENERATING
        )
    }
}

private val RESUME_REQUEUE_STATUSES = setOf(
    IllustrationAutomationTask.Status.PAUSED,
    IllustrationAutomationTask.Status.FAILED,
    IllustrationAutomationTask.Status.CANCELLED,
    IllustrationAutomationTask.Status.QUEUED
)

/**
 * Resolves the next `(startChapterIndex, chapterCount)` for resuming a stopped batch pre-generation
 * run by locating the first unfinished chapter inside the previous target range.
 */
internal fun resolvePreGenResumeRange(
    lastRun: BookPreGenRunState?,
    tasks: List<IllustrationAutomationTask>,
    illustratedChapters: Set<Int>,
    currentChapterIndex: Int,
    defaultChapterCount: Int,
    totalChapters: Int
): Pair<Int, Int> {
    if (totalChapters <= 0) return currentChapterIndex to defaultChapterCount
    if (lastRun == null || lastRun.targetChapters <= 0) {
        return currentChapterIndex to defaultChapterCount
    }
    val start = lastRun.startChapterIndex.coerceIn(0, totalChapters - 1)
    val end = (start + lastRun.targetChapters - 1).coerceIn(start, totalChapters - 1)
    val latestByChapter = tasks.groupBy { it.chapterIndex }.mapValues { (_, list) ->
        list.maxWithOrNull(compareBy<IllustrationAutomationTask> { it.updatedAt }.thenBy { it.createdAt })
    }
    val firstUnfinished = (start..end).firstOrNull { chapterIndex ->
        val task = latestByChapter[chapterIndex]
        val needsRetry = task != null && task.status in RESUME_REQUEUE_STATUSES
        val notDoneYet = task?.status != IllustrationAutomationTask.Status.COMPLETED &&
            chapterIndex !in illustratedChapters
        needsRetry || notDoneYet
    }
    return if (firstUnfinished != null) {
        firstUnfinished to (end - firstUnfinished + 1)
    } else {
        currentChapterIndex to defaultChapterCount
    }
}
