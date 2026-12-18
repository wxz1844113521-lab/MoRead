package com.mozhi.reader.feature.illustrationv2.center

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.ImageRecipeCodec
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationDefaultsStore
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.isResumable
import com.mozhi.reader.core.illustration.vision.VisionSetupStore
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class IllustrationCenterSection(val routeArg: String) {
    CREATE("create"), GALLERY("gallery"), CHARACTERS("characters"), LORE("lore"), SETTINGS("settings");

    companion object {
        fun fromRoute(value: String?): IllustrationCenterSection =
            if (value.equals("worldbook", ignoreCase = true)) LORE
            else entries.firstOrNull { it.routeArg.equals(value, ignoreCase = true) } ?: CREATE
    }
}

data class IllustrationCenterState(
    val ready: Boolean = false,
    val bookId: Long = 0L,
    val chapterIndex: Int = -1,
    val bookTitle: String = "",
    val chapterTitle: String = "",
    /** Chapter index -> chapter title for consistent labels across gallery/history UI. */
    val chapterTitles: Map<Int, String> = emptyMap(),
    val gallery: List<IllustrationEntity> = emptyList(),
    val error: String? = null,
    /** True by default; false only while the manually reopened 「智绘阅读」 onboarding wizard is open. */
    val visionSetupDone: Boolean = true,
    val visionSetupSaving: Boolean = false,
    val automationPolicy: IllustrationAutomationPolicy? = null,
    /** Global fallback policy used for books without a per-book policy; null when never configured. */
    val newBookDefaultPolicy: IllustrationAutomationPolicy? = null,
    val defaultPolicySaving: Boolean = false,
    val defaultPolicyNotice: String? = null,
    val defaultPolicyNoticeIsError: Boolean = false,
    val directorPresets: List<Pair<String, String>> = emptyList(),
    val activeDirectorPresetId: String? = null,
    val directorFollowModel: Boolean = true,
    val loreActiveCount: Int = 0,
    val lockedCharacterCount: Int = 0,
    val galleryBusyId: Long? = null,
    val galleryNotice: String? = null,
    val galleryNoticeIsError: Boolean = false,
    val automationTasks: List<IllustrationAutomationTask> = emptyList()
) {
    val hasBook: Boolean get() = bookId > 0L && chapterIndex >= 0 && error == null
}

@HiltViewModel
class IllustrationCenterViewModel @Inject constructor(
    private val library: LibraryRepository,
    private val illustrations: IllustrationRepository,
    private val automation: IllustrationAutomationRepository,
    private val automationScheduler: IllustrationAutomationScheduler,
    private val defaultsStore: IllustrationAutomationDefaultsStore,
    private val runtime: NovelAiIllustrationRuntime,
    private val media: AiMediaGenerationService,
    @ApplicationContext private val context: Context
) : ViewModel() {
    /** Compatibility constructor for tests or callers created before the global default store was added. */
    constructor(
        library: LibraryRepository,
        illustrations: IllustrationRepository,
        automation: IllustrationAutomationRepository,
        automationScheduler: IllustrationAutomationScheduler,
        runtime: NovelAiIllustrationRuntime,
        media: AiMediaGenerationService,
        context: Context
    ) : this(
        library, illustrations, automation, automationScheduler,
        IllustrationAutomationDefaultsStore.defaultsOnly(), runtime, media, context
    )

    private val mutable = MutableStateFlow(IllustrationCenterState())
    val state = mutable.asStateFlow()
    private val setupStore = VisionSetupStore(File(context.filesDir, "nai-vision/setup-v1.json"))
    private var observedBook = -1L
    private var requestedBook = -1L
    private var requestedChapter = -2

    fun open(bookId: Long, chapter: Int) {
        if (bookId == requestedBook && chapter == requestedChapter && mutable.value.ready) return
        requestedBook = bookId
        requestedChapter = chapter
        if (bookId <= 0L) {
            mutable.value = IllustrationCenterState(ready = true)
            return
        }
        viewModelScope.launch {
            val book = library.getBook(bookId)
            if (book == null || book.removedAt != 0L) {
                mutable.value = IllustrationCenterState(ready = true, bookId = bookId,
                    error = context.getString(R.string.iv2_center_book_missing))
                return@launch
            }
            val resolved = (if (chapter >= 0) chapter else book.maxReachedChapterIndex).coerceAtLeast(0)
            val chapterEntity = library.getChapter(bookId, resolved)
            val chapterTitles = runCatching { library.getChapters(bookId) }.getOrDefault(emptyList())
                .associate { it.chapterIndex to it.title }
            mutable.value = IllustrationCenterState(ready = true, bookId = bookId, chapterIndex = resolved,
                bookTitle = book.title, chapterTitle = chapterEntity?.title.orEmpty(), chapterTitles = chapterTitles)
            if (observedBook != bookId) {
                observedBook = bookId
                launch {
                    illustrations.observeForBook(bookId).collectLatest { items ->
                        mutable.value = mutable.value.copy(gallery = items.sortedByDescending { it.createdAt })
                    }
                }
                launch {
                    runCatching {
                        automation.observeTasks(bookId).collectLatest { tasks ->
                            mutable.value = mutable.value.copy(automationTasks = tasks)
                        }
                    }
                }
            }
            loadVisionOverview(bookId)
        }
    }

    /** Reads the persisted automation policy, presets, lore and character counts for the settings overview. */
    fun loadVisionOverview(bookId: Long = mutable.value.bookId) {
        if (bookId <= 0L) return
        viewModelScope.launch {
            val overview = withContext(Dispatchers.IO) {
                runCatching {
                    val policy = automation.policy(bookId)
                    val defaultPolicy = defaultsStore.configuredDefaultPolicy()
                    val presetFile = runtime.directorPresets.load()
                    val loreCount = runtime.lore.snapshot(bookId).entries.count {
                        it.enabled && (it.scope == LoreScope.GLOBAL || it.bookId == bookId)
                    }
                    val locked = runtime.lockedCharacterCount(bookId)
                    VisionOverview(policy, defaultPolicy, presetFile.presets.map { it.id to it.name },
                        presetFile.activePresetId, presetFile.followModelType, loreCount, locked)
                }.getOrNull()
            } ?: return@launch
            if (mutable.value.bookId == bookId) {
                mutable.value = mutable.value.copy(
                    automationPolicy = overview.policy,
                    newBookDefaultPolicy = overview.defaultPolicy,
                    directorPresets = overview.presets,
                    activeDirectorPresetId = overview.activePresetId,
                    directorFollowModel = overview.followModel,
                    loreActiveCount = overview.loreCount,
                    lockedCharacterCount = overview.lockedCount,
                    // The onboarding wizard is manual-only now: never auto-open it on first entry.
                    visionSetupDone = true
                )
            }
        }
    }

    /**
     * Persists the onboarding choices: automation policy (mode/density/quota/background), director preset
     * selection and the initialized marker, then re-schedules any pending automation tasks of this book.
     */
    fun saveVisionSetup(policy: IllustrationAutomationPolicy, directorPresetId: String?, followModel: Boolean) {
        val bookId = mutable.value.bookId
        if (bookId <= 0L) return
        mutable.value = mutable.value.copy(visionSetupSaving = true, error = null)
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    automation.savePolicy(bookId, policy, System.currentTimeMillis())
                    when {
                        followModel -> runtime.directorPresets.setFollowModelType(true)
                        directorPresetId != null -> runtime.directorPresets.setActivePreset(directorPresetId)
                    }
                    setupStore.markInitialized(bookId)
                    runtime.directorPresets.load()
                }.also {
                    if (policy.mode != IllustrationAutomationMode.MANUAL) {
                        val resolvedChapter = mutable.value.chapterIndex.takeIf { it >= 0 }
                            ?: library.getBook(bookId)?.lastReadChapterIndex
                            ?: 0
                        automationScheduler.enqueueForPosition(bookId, resolvedChapter)
                    } else {
                        automationScheduler.scheduleBook(bookId)
                    }
                }
            }
            result.onSuccess { presetFile ->
                if (mutable.value.bookId == bookId) {
                    mutable.value = mutable.value.copy(
                        visionSetupSaving = false,
                        visionSetupDone = true,
                        automationPolicy = policy,
                        directorPresets = presetFile.presets.map { it.id to it.name },
                        activeDirectorPresetId = presetFile.activePresetId,
                        directorFollowModel = presetFile.followModelType
                    )
                }
            }.onFailure { error ->
                if (mutable.value.bookId == bookId) {
                    mutable.value = mutable.value.copy(visionSetupSaving = false,
                        error = error.message ?: context.getString(R.string.iv2_center_book_missing))
                }
            }
        }
    }

    /** Persists the current book's automation policy as the global default for future books. */
    fun saveCurrentPolicyAsDefault() {
        val bookId = mutable.value.bookId
        if (bookId <= 0L || mutable.value.defaultPolicySaving) return
        mutable.value = mutable.value.copy(defaultPolicySaving = true, defaultPolicyNotice = null)
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val policy = mutable.value.automationPolicy ?: automation.policy(bookId)
                    defaultsStore.saveDefaultPolicy(policy)
                    policy
                }
            }
            result.onSuccess { policy ->
                if (mutable.value.bookId == bookId) {
                    mutable.value = mutable.value.copy(
                        defaultPolicySaving = false,
                        newBookDefaultPolicy = policy,
                        defaultPolicyNotice = context.getString(R.string.vision_settings_default_saved),
                        defaultPolicyNoticeIsError = false
                    )
                }
            }.onFailure { error ->
                if (mutable.value.bookId == bookId) {
                    mutable.value = mutable.value.copy(
                        defaultPolicySaving = false,
                        defaultPolicyNotice = error.message
                            ?: context.getString(R.string.vision_settings_default_save_failed),
                        defaultPolicyNoticeIsError = true
                    )
                }
            }
        }
    }

    /** Re-opens the onboarding wizard without discarding current settings. */
    fun reopenVisionSetup() {
        mutable.value = mutable.value.copy(visionSetupDone = false, error = null)
    }

    /** Closes the manually opened onboarding wizard without discarding current settings. */
    fun dismissVisionSetup() {
        mutable.value = mutable.value.copy(visionSetupDone = true, error = null)
    }

    fun clearGalleryNotice() {
        mutable.value = mutable.value.copy(galleryNotice = null)
    }

    fun setGalleryCover(item: IllustrationEntity) {
        val bookId = mutable.value.bookId
        if (bookId <= 0L) return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { library.replaceBookCover(bookId, item.imagePath) }
            }.onSuccess {
                mutable.value = mutable.value.copy(galleryNotice = context.getString(R.string.i18n_cleanup_cover_set_chapter, (item.chapterIndex ?: 0) + 1), galleryNoticeIsError = false)
            }.onFailure { error ->
                mutable.value = mutable.value.copy(galleryNotice = error.message ?: context.getString(R.string.i18n_cleanup_cover_set_failed), galleryNoticeIsError = true)
            }
        }
    }

    fun toggleGalleryFavorite(item: IllustrationEntity) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { illustrations.setFavorite(item.id, !item.favorite) }
            }.onFailure { error ->
                mutable.value = mutable.value.copy(galleryNotice = error.message ?: context.getString(R.string.i18n_cleanup_favorite_failed), galleryNoticeIsError = true)
            }
        }
    }

    fun deleteGalleryItem(item: IllustrationEntity) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { illustrations.delete(item, confirmedUses = true) }
            }.onSuccess {
                mutable.value = mutable.value.copy(galleryNotice = context.getString(R.string.i18n_cleanup_illustration_deleted), galleryNoticeIsError = false)
            }.onFailure { error ->
                mutable.value = mutable.value.copy(galleryNotice = error.message ?: context.getString(R.string.i18n_cleanup_delete_failed), galleryNoticeIsError = true)
            }
        }
    }

    /** 批量收藏 / 取消收藏图库中选中的插图。 */
    fun batchSetGalleryFavorite(items: List<IllustrationEntity>, favorite: Boolean) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { items.forEach { illustrations.setFavorite(it.id, favorite) } }
            }.onSuccess {
                mutable.value = mutable.value.copy(
                    galleryNotice = context.getString(if (favorite) R.string.i18n_cleanup_favorited_count else R.string.i18n_cleanup_unfavorited_count, items.size),
                    galleryNoticeIsError = false)
            }.onFailure { error ->
                mutable.value = mutable.value.copy(galleryNotice = error.message ?: context.getString(R.string.i18n_cleanup_batch_favorite_failed), galleryNoticeIsError = true)
            }
        }
    }

    /** 批量删除图库中选中的插图（视为已确认引用）。 */
    fun batchDeleteGalleryItems(items: List<IllustrationEntity>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            var deleted = 0
            var failure: String? = null
            withContext(Dispatchers.IO) {
                items.forEach { item ->
                    runCatching { illustrations.delete(item, confirmedUses = true) }
                        .onSuccess { deleted++ }
                        .onFailure { failure = it.message ?: context.getString(R.string.i18n_cleanup_delete_failed) }
                }
            }
            mutable.value = mutable.value.copy(
                galleryNotice = failure?.let { context.getString(R.string.i18n_cleanup_delete_partial_failed, deleted, it) } ?: context.getString(R.string.i18n_cleanup_deleted_count, deleted),
                galleryNoticeIsError = failure != null)
        }
    }

    /** 基于现有插图做图生图/局部重绘：若本书保存了蒙版则一并提交，生成结果作为新插图入库。 */
    fun repaintGalleryItem(item: IllustrationEntity) {
        val bookId = mutable.value.bookId
        if (bookId <= 0L || mutable.value.galleryBusyId != null) return
        if (!File(item.imagePath).isFile) {
            mutable.value = mutable.value.copy(galleryNotice = context.getString(R.string.i18n_cleanup_redraw_source_missing), galleryNoticeIsError = true)
            return
        }
        mutable.value = mutable.value.copy(galleryBusyId = item.id, galleryNotice = null)
        viewModelScope.launch {
            var usedMask = false
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val mask = runtime.maskFile(bookId).takeIf { it.isFile }?.absolutePath
                    usedMask = mask != null
                    val fallback = item.sourceText.ifBlank { item.displayName.ifBlank { context.getString(R.string.i18n_cleanup_label_illustration) } }
                    val recipe = runCatching { ImageRecipeCodec.decode(item.recipeJson) }.getOrNull()
                    media.generateIllustration(
                        bookId = bookId,
                        chapterIndex = item.chapterIndex,
                        charOffset = item.charOffset,
                        sourceText = fallback,
                        prompt = item.prompt.ifBlank { fallback },
                        personaId = item.createdByPersonaId,
                        textAnchorJson = item.textAnchorJson,
                        persist = true,
                        recipe = recipe,
                        inputImagePath = item.imagePath,
                        maskPath = mask,
                        redrawStrength = 0.55f
                    )
                }
            }
            result.onSuccess {
                mutable.value = mutable.value.copy(
                    galleryBusyId = null,
                    galleryNotice = context.getString(if (usedMask) R.string.i18n_cleanup_redraw_mask_saved else R.string.i18n_cleanup_redraw_saved),
                    galleryNoticeIsError = false
                )
            }.onFailure { error ->
                mutable.value = mutable.value.copy(
                    galleryBusyId = null,
                    galleryNotice = error.message ?: context.getString(R.string.i18n_cleanup_redraw_failed),
                    galleryNoticeIsError = true
                )
            }
        }
    }

    /** 一键补画本书所有失败/暂停/结果待核对章节：沿用已有会话逐章重排。 */
    fun retryAllFailedAutomationTasks() {
        val bookId = mutable.value.bookId
        if (bookId <= 0L) return
        viewModelScope.launch {
            val chapters = mutable.value.automationTasks
                .filter { it.status == IllustrationAutomationTask.Status.FAILED ||
                    it.status == IllustrationAutomationTask.Status.PAUSED ||
                    it.status == IllustrationAutomationTask.Status.UNKNOWN_RESULT }
                .map { it.chapterIndex }.distinct().sorted()
            if (chapters.isEmpty()) {
                mutable.value = mutable.value.copy(
                    galleryNotice = context.getString(R.string.v132_queue_retry_all_none),
                    galleryNoticeIsError = false)
                return@launch
            }
            var queued = 0
            var failure: String? = null
            withContext(Dispatchers.IO) {
                chapters.forEach { chapter ->
                    runCatching { automationScheduler.retryChapterUnfinished(bookId, chapter) }
                        .onSuccess { if (it) queued++ }
                        .onFailure { failure = it.message ?: it.javaClass.simpleName }
                }
            }
            val failureMessage = failure
            mutable.value = mutable.value.copy(
                galleryNotice = if (failureMessage != null) context.getString(R.string.v132_queue_action_failed, failureMessage)
                    else if (queued > 0) context.getString(R.string.v132_queue_retry_all_done, queued)
                    else context.getString(R.string.v132_queue_retry_all_none),
                galleryNoticeIsError = failureMessage != null)
        }
    }

    /** 队列卡片「补画重试」：重试单章未完成配图。 */
    fun retryAutomationChapter(chapterIndex: Int) {
        val bookId = mutable.value.bookId
        if (bookId <= 0L || chapterIndex < 0) return
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching { automationScheduler.retryChapterUnfinished(bookId, chapterIndex) }
            }
            outcome.onSuccess { retried ->
                mutable.value = mutable.value.copy(
                    galleryNotice = if (retried) context.getString(R.string.v132_queue_retry_all_done, 1)
                    else context.getString(R.string.v132_queue_retry_all_none),
                    galleryNoticeIsError = false)
            }.onFailure { error ->
                mutable.value = mutable.value.copy(
                    galleryNotice = context.getString(R.string.v132_queue_action_failed, error.message ?: error.javaClass.simpleName),
                    galleryNoticeIsError = true)
            }
        }
    }

    /** 队列卡片「取消」：取消单条任务。 */
    fun cancelAutomationTask(taskId: String) {
        if (taskId.isBlank()) return
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { automation.cancelTask(taskId, System.currentTimeMillis()) } }
                .onFailure { error ->
                    mutable.value = mutable.value.copy(
                        galleryNotice = context.getString(R.string.v132_queue_action_failed, error.message ?: error.javaClass.simpleName),
                        galleryNoticeIsError = true)
                }
        }
    }

    /** 停止本书全部进行中/失败队列任务。 */
    fun stopAllAutomationTasks() {
        val bookId = mutable.value.bookId
        if (bookId <= 0L) return
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val now = System.currentTimeMillis()
                    mutable.value.automationTasks
                        .filter { it.status.isResumable() || it.status == IllustrationAutomationTask.Status.FAILED }
                        .forEach { automation.cancelTask(it.id, now) }
                }
            }
            result.onSuccess {
                mutable.value = mutable.value.copy(galleryNotice = context.getString(R.string.v132_queue_stopped), galleryNoticeIsError = false)
            }.onFailure { error ->
                mutable.value = mutable.value.copy(
                    galleryNotice = context.getString(R.string.v132_queue_action_failed, error.message ?: error.javaClass.simpleName),
                    galleryNoticeIsError = true)
            }
        }
    }

    private data class VisionOverview(
        val policy: IllustrationAutomationPolicy,
        val defaultPolicy: IllustrationAutomationPolicy?,
        val presets: List<Pair<String, String>>,
        val activePresetId: String?,
        val followModel: Boolean,
        val loreCount: Int,
        val lockedCount: Int
    )
}