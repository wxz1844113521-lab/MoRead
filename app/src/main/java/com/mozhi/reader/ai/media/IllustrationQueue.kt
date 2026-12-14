package com.mozhi.reader.ai.media

import androidx.room.withTransaction
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.IllustrationQueueEntity
import com.mozhi.reader.core.di.ApplicationScope
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.retrieval.ReadingScope
import com.mozhi.reader.feature.illustration.dispatchGenerationSlots
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class IllustrationQueueSummary(
    val total: Int,
    val done: Int,
    val failed: Int,
    val waiting: Int,
    val running: Int
) {
    val completed: Int get() = done + failed
    val fraction: Float get() = if (total == 0) 0f else completed.toFloat() / total

    companion object {
        fun from(rows: List<IllustrationQueueEntity>): IllustrationQueueSummary =
            IllustrationQueueSummary(
                total = rows.size,
                done = rows.count { it.status == "done" },
                failed = rows.count { it.status == "failed" },
                waiting = rows.count { it.status == "pending" },
                running = rows.count { it.status == "running" }
            )
    }
}

/** Durable per-chapter checkpoints. Pausing finishes the paid request already in flight. */
@Singleton
class IllustrationQueue @Inject constructor(
    private val database: MoReadDatabase,
    private val library: LibraryRepository,
    private val recipes: ImageConsistencyRepository,
    private val media: AiMediaGenerationService,
    private val imageApiSettings: ImageApiSettingsStore,
    private val channelResolver: ImageGenerationChannelResolver,
    @ApplicationScope private val scope: CoroutineScope
) {
    private val active = ConcurrentHashMap.newKeySet<Long>()
    private val stop = ConcurrentHashMap.newKeySet<Long>()
    val running = MutableStateFlow<Set<Long>>(emptySet())
    val guardStates = MutableStateFlow<Map<Long, IllustrationQueueGuardState>>(emptyMap())
    private val dao get() = database.imageConsistencyDao()
    private val guardStore: IllustrationQueueGuardStore? by lazy {
        runCatching { IllustrationQueueGuardStore(recipes.taskFilesDir()) }.getOrNull()
    }

    fun guardState(bookId: Long): IllustrationQueueGuardState {
        guardStates.value[bookId]?.let { return it }
        val loaded = guardStore?.load(bookId) ?: IllustrationQueueGuardState(bookId)
        guardStates.update { it + (bookId to loaded) }
        return loaded
    }

    fun resetGuard(bookId: Long) {
        val cleared = IllustrationQueueGuardState(bookId)
        guardStore?.save(cleared)
        guardStates.update { it + (bookId to cleared) }
    }

    private fun updateGuard(bookId: Long, transform: (IllustrationQueueGuardState) -> IllustrationQueueGuardState) {
        val next = transform(guardState(bookId))
        guardStore?.save(next)
        guardStates.update { it + (bookId to next) }
    }

    suspend fun prepare(bookId: Long, first: Int, last: Int): List<IllustrationQueueEntity> {
        require(first >= 0 && last >= first && last - first < 100) { "每次请选择 1–100 章" }
        val book = library.getBook(bookId)?.takeIf { it.removedAt == 0L } ?: error("书籍正文已移除")
        val boundary = ReadingScope.uptoProgress(book)
        require(last <= boundary.maxChapterIndex) { "只能为已读章节生成插图" }
        val time = System.currentTimeMillis()
        return library.getChapters(bookId).filter { it.chapterIndex in first..last }.mapNotNull { chapter ->
            currentCoroutineContext().ensureActive()
            val source = boundary.readableText(chapter.chapterIndex, library.readChapterText(bookId, chapter))
            if (source.isBlank()) null else {
                try {
                    val recipe = recipes.plan(bookId, chapter.chapterIndex, source, useReferences = true).copy(
                        purpose = com.mozhi.reader.core.media.ImagePurpose.INLINE,
                        automaticRouting = imageApiSettings.currentGenerationDispatchSettings().enabled
                    )
                    IllustrationQueueEntity(
                        id = UUID.randomUUID().toString(),
                        bookId = bookId,
                        chapterIndex = chapter.chapterIndex,
                        sourceText = source,
                        recipeJson = recipe.encode(),
                        status = if (recipe.planStatus == ImagePlanStatus.DEGRADED_FALLBACK) "failed" else "pending",
                        error = if (recipe.planStatus == ImagePlanStatus.DEGRADED_FALLBACK) {
                            "场景整理失败，尚未调用生图服务。请重新配置提示词模型后再试。"
                        } else "",
                        createdAt = time
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    // One oversized or otherwise invalid chapter must not discard the
                    // remaining batch. Persist a failed row so the user can inspect/retry it.
                    IllustrationQueueEntity(
                        id = UUID.randomUUID().toString(),
                        bookId = bookId,
                        chapterIndex = chapter.chapterIndex,
                        sourceText = source,
                        recipeJson = ImageRecipe(planStatus = ImagePlanStatus.DEGRADED_FALLBACK,
                            planFailureReason = "chapter-preparation-failed").encode(),
                        status = "failed",
                        error = error.message.orEmpty().ifBlank { error.javaClass.simpleName }.take(500),
                        createdAt = time
                    )
                }
            }
        }
    }

    suspend fun enqueue(rows: List<IllustrationQueueEntity>) {
        require(rows.isNotEmpty())
        check(rows.none { it.bookId in active }) { "请先暂停当前队列" }
        dao.saveQueue(rows)
    }

    fun pause(bookId: Long) { stop.add(bookId) }

    fun start(bookId: Long, onlyId: String? = null, trialLimit: Int = 0) {
        startReserved(bookId, onlyId?.let(::setOf), reserved = false, trialLimit = trialLimit)
    }

    private fun startReserved(bookId: Long, onlyIds: Set<String>?, reserved: Boolean, trialLimit: Int = 0) {
        if (!reserved && !active.add(bookId)) return
        if (reserved && !active.contains(bookId)) return
        val existingGuard = guardState(bookId)
        if (existingGuard.circuitTripped && onlyIds == null) {
            active.remove(bookId)
            return
        }
        if (existingGuard.pausedForReview) {
            updateGuard(bookId) { it.copy(pausedForReview = false) }
        }
        stop.remove(bookId)
        running.update { it + bookId }
        scope.launch {
            try {
                val allPending = dao.queue(bookId).filter {
                    it.status == "pending" && (onlyIds == null || it.id in onlyIds)
                }
                val pending = if (trialLimit > 0) allPending.take(trialLimit) else allPending
                val hasMoreAfterTrial = trialLimit > 0 && allPending.size > pending.size
                val decodedRecipes = pending.associate { row ->
                    row.id to ImageRecipeCodec.decode(row.recipeJson)
                }
                val dispatch = imageApiSettings.currentGenerationDispatchSettings().normalized()
                val channelsByRequirements =
                    mutableMapOf<ImageGenerationChannelRequirements, List<ImageGenerationChannel>>()
                val jobs = pending.map { row ->
                    val decodedRecipe = decodedRecipes[row.id]
                    val compatibleChannels = if (dispatch.enabled && decodedRecipe != null) {
                        val requirements = decodedRecipe.generationChannelRequirements()
                        channelsByRequirements.getOrPut(requirements) {
                            channelResolver.resolve(dispatch, requirements)
                        }
                    } else {
                        emptyList()
                    }
                    QueueGenerationJob(row, decodedRecipe, compatibleChannels)
                }
                val rotation = ImageChannelRotation()
                val scheduled = jobs.map { job ->
                    val pinnedRecipe = job.recipe?.takeIf {
                        it.generationChannelBound || !it.automaticRouting || !dispatch.enabled
                    }
                    val pinnedChannel = pinnedRecipe?.let { recipe ->
                        if (recipe.generationChannelBound && recipe.generationChannelPresetId == null &&
                            recipe.generationChannelConfigHash.isBlank()) null else {
                            val presetId = recipe.generationChannelPresetId
                            job.channels.firstOrNull { it.presetId == presetId }
                                ?: channelResolver.resolveOne(presetId, recipe.generationChannelRequirements())
                        }
                    }
                    val channel = if (pinnedRecipe != null) pinnedChannel
                        else job.channels.takeIf { dispatch.enabled && it.isNotEmpty() }?.let(rotation::next)
                    job to channel
                }
                val availableLanes = scheduled.mapNotNull { (_, channel) -> channel?.resolved?.let(ImageGenerationLanes::identity) }.distinct().size
                val concurrency = if (dispatch.enabled) dispatch.maxConcurrency.coerceAtMost(availableLanes.coerceAtLeast(1)) else 1
                dispatchGenerationSlots(scheduled, concurrency,
                    laneKey = { (_, channel) -> channel?.resolved?.let(ImageGenerationLanes::identity) }
                ) { (job, channel) ->
                    if (bookId in stop || guardState(bookId).circuitTripped) return@dispatchGenerationSlots
                    if (dispatch.enabled && job.channels.isEmpty() && channel == null && job.recipe?.generationChannelBound != true) {
                        dao.saveQueue(
                            job.row.copy(
                                status = "failed",
                                error = "没有兼容的生图渠道，请检查模型、人物、参考图和 seed 能力"
                            )
                        )
                        recordQueueFailure(bookId, IllegalStateException("没有兼容的生图渠道"))
                        return@dispatchGenerationSlots
                    }
                    processQueueRow(bookId, job.row, channel, job.recipe, dispatch.enabled)
                }
                if (hasMoreAfterTrial && bookId !in stop && !guardState(bookId).circuitTripped) {
                    updateGuard(bookId) { it.copy(pausedForReview = true) }
                }
            } finally {
                active.remove(bookId)
                stop.remove(bookId)
                running.update { it - bookId }
            }
        }
    }

    private data class QueueGenerationJob(
        val row: IllustrationQueueEntity,
        val recipe: ImageRecipe?,
        val channels: List<ImageGenerationChannel>
    )

    private suspend fun processQueueRow(
        bookId: Long,
        row: IllustrationQueueEntity,
        channel: ImageGenerationChannel?,
        decodedRecipe: ImageRecipe?,
        dispatchEnabled: Boolean
    ) {
        if (bookId in stop) return
        val book = library.getBook(bookId)?.takeIf { it.removedAt == 0L } ?: return
        if (row.chapterIndex > book.maxReachedChapterIndex) return
        val storedRecipe = decodedRecipe ?: run {
            dao.saveQueue(row.copy(status = "failed", error = "配方无法读取，请重新编排"))
            return
        }
        if (channel == null || storedRecipe.generationChannelBound &&
            storedRecipe.generationChannelConfigHash.isNotBlank() &&
            !channel.resolved.matchesSavedConfigurationHash(storedRecipe.generationChannelConfigHash)) {
            dao.saveQueue(row.copy(status = "failed", error = "原生成渠道不可用，请恢复该方案后重试"))
            return
        }
        val recipe = storedRecipe.copy(
            backend = channel.resolved.label,
            generationChannelPresetId = channel.presetId,
            generationChannelBound = true,
            generationChannelConfigHash = channel.configurationHash()
        )
        dao.saveQueue(row.copy(status = "running", recipeJson = recipe.encode(), error = ""))
        try {
            val chapter = library.getChapter(bookId, row.chapterIndex)
                ?: error("原文章节已变化，请重新编排")
            val readable = ReadingScope.uptoProgress(book).readableText(
                row.chapterIndex,
                library.readChapterText(bookId, chapter)
            )
            require(readable.startsWith(row.sourceText)) { "正文或已读范围已变化，请重新编排这一章" }
            val generated = media.generateIllustration(
                bookId,
                row.chapterIndex,
                null,
                row.sourceText,
                recipe.shot.text(),
                null,
                persist = false,
                recipe = recipe,
                // A retry started with dispatch off is fixed. Let the service restore it by ID
                // and verify its hash, preserving the cancellation check for scheduled auto jobs.
                resolvedClient = channel.resolved.takeIf { dispatchEnabled },
                automation = true,
                beforePaidRequest = {
                    bookId !in stop && library.getBook(bookId)?.let { current ->
                        current.removedAt == 0L &&
                            current.textVersion == book.textVersion &&
                            ReadingScope.uptoProgress(current).allowsPosition(
                                row.chapterIndex,
                                row.sourceText.length
                            )
                    } == true
                }
            )
            withContext(NonCancellable) {
                database.withTransaction {
                    val id = database.illustrationDao().insert(generated)
                    dao.saveQueue(
                        row.copy(
                            status = "done",
                            recipeJson = recipe.encode(),
                            illustrationId = id,
                            error = ""
                        )
                    )
                }
            }
            updateGuard(bookId) {
                if (it.consecutiveFailures == 0 && !it.circuitTripped) it
                else it.copy(consecutiveFailures = 0, circuitTripped = false, lastErrorKind = null, lastErrorMessage = "")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            dao.saveQueue(
                row.copy(
                    status = "failed",
                    recipeJson = recipe.encode(),
                    error = error.message.orEmpty().take(500)
                )
            )
            recordQueueFailure(bookId, error)
        }
    }

    private fun recordQueueFailure(bookId: Long, error: Throwable) {
        val kind = IllustrationQueueGuardStore.classifyError(error)
        val immediateTrip = kind == ImageBatchErrorKind.AUTH || kind == ImageBatchErrorKind.BUDGET_EXCEEDED
        updateGuard(bookId) { current ->
            val nextCount = current.consecutiveFailures + 1
            val tripped = immediateTrip || nextCount >= IllustrationQueueGuardStore.DEFAULT_CIRCUIT_THRESHOLD
            current.copy(
                consecutiveFailures = nextCount,
                circuitTripped = tripped,
                lastErrorKind = kind,
                lastErrorMessage = error.message.orEmpty().take(200)
            )
        }
        if (guardState(bookId).circuitTripped) stop.add(bookId)
    }

    /** 只把失败项恢复为等待，已完成记录和插图保持不变。 */
    suspend fun retryFailed(bookId: Long) {
        check(active.add(bookId)) { "请先暂停当前队列" }
        try {
            val failedIds = database.withTransaction {
                val failed = dao.queue(bookId).filter { it.status == "failed" }
                if (failed.isNotEmpty()) {
                    dao.saveQueue(failed.map { it.forRetry() })
                }
                failed.mapTo(hashSetOf()) { it.id }
            }
            if (failedIds.isEmpty()) {
                active.remove(bookId)
                running.update { it - bookId }
            } else {
                startReserved(bookId, onlyIds = failedIds, reserved = true)
            }
        } catch (error: Throwable) {
            active.remove(bookId)
            running.update { it - bookId }
            throw error
        }
    }

    suspend fun retry(row: IllustrationQueueEntity) {
        check(row.bookId !in active) { "请先暂停队列" }
        require(row.status == "failed" || row.status == "running")
        dao.saveQueue(row.forRetry())
        start(row.bookId, onlyId = row.id)
    }

    /**
     * 只移除队列记录，不碰已经落库的插图。
     * 正在生成的任务不能在这里删，否则完成回写会重新插入一条记录。
     */
    suspend fun remove(row: IllustrationQueueEntity) {
        check(row.bookId !in active) { "请先暂停队列" }
        check(row.status != "running") { "正在生成的任务请先暂停" }
        dao.deleteQueue(row.id)
    }

    /** Legacy failed rows already attempted their saved preset before this flag existed. */
    private fun IllustrationQueueEntity.forRetry(): IllustrationQueueEntity {
        val recipe = ImageRecipeCodec.decode(recipeJson)
        val bound = recipe?.takeIf { it.generationChannelPresetId != null }?.copy(generationChannelBound = true)
        return copy(status = "pending", error = "", recipeJson = bound?.encode() ?: recipeJson)
    }
}
