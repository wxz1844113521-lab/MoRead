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
import java.util.concurrent.atomic.AtomicInteger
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
    private val dao get() = database.imageConsistencyDao()

    suspend fun prepare(bookId: Long, first: Int, last: Int): List<IllustrationQueueEntity> {
        require(first >= 0 && last >= first && last - first < 100) { "每次请选择 1–100 章" }
        val book = library.getBook(bookId)?.takeIf { it.removedAt == 0L } ?: error("书籍正文已移除")
        val boundary = ReadingScope.uptoProgress(book)
        require(last <= boundary.maxChapterIndex) { "只能为已读章节生成插图" }
        val time = System.currentTimeMillis()
        return library.getChapters(bookId).filter { it.chapterIndex in first..last }.mapNotNull { chapter ->
            currentCoroutineContext().ensureActive()
            val source = boundary.readableText(chapter.chapterIndex, library.readChapterText(bookId, chapter)).take(12_000)
            if (source.isBlank()) null else IllustrationQueueEntity(UUID.randomUUID().toString(), bookId, chapter.chapterIndex,
                source, recipes.plan(bookId, chapter.chapterIndex, source, useReferences = true).encode(), createdAt = time)
        }
    }

    suspend fun enqueue(rows: List<IllustrationQueueEntity>) {
        require(rows.isNotEmpty())
        check(rows.none { it.bookId in active }) { "请先暂停当前队列" }
        dao.saveQueue(rows)
    }

    fun pause(bookId: Long) { stop.add(bookId) }

    fun start(bookId: Long, onlyId: String? = null) {
        startReserved(bookId, onlyId?.let(::setOf), reserved = false)
    }

    private fun startReserved(bookId: Long, onlyIds: Set<String>?, reserved: Boolean) {
        if (!reserved && !active.add(bookId)) return
        if (reserved && !active.contains(bookId)) return
        stop.remove(bookId)
        running.update { it + bookId }
        scope.launch {
            try {
                val pending = dao.queue(bookId).filter {
                    it.status == "pending" && (onlyIds == null || it.id in onlyIds)
                }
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
                val availableLanes = jobs.maxOfOrNull { it.channels.size } ?: 0
                val concurrency = availableLanes
                    .takeIf { it > 1 }
                    ?.let { dispatch.maxConcurrency.coerceAtMost(it) }
                    ?: 1
                val cursor = AtomicInteger(0)
                dispatchGenerationSlots(jobs, concurrency) { job ->
                    if (bookId in stop) return@dispatchGenerationSlots
                    if (dispatch.enabled && job.channels.isEmpty()) {
                        dao.saveQueue(
                            job.row.copy(
                                status = "failed",
                                error = "没有兼容的生图渠道，请检查模型、人物、参考图和 seed 能力"
                            )
                        )
                        return@dispatchGenerationSlots
                    }
                    val channel = job.channels
                        .takeIf { dispatch.enabled && it.isNotEmpty() }
                        ?.let { lanes -> lanes[cursor.getAndIncrement() % lanes.size] }
                    processQueueRow(bookId, job.row, channel, job.recipe)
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
        decodedRecipe: ImageRecipe?
    ) {
        if (bookId in stop) return
        val book = library.getBook(bookId)?.takeIf { it.removedAt == 0L } ?: return
        if (row.chapterIndex > book.maxReachedChapterIndex) return
        val storedRecipe = decodedRecipe ?: run {
            dao.saveQueue(row.copy(status = "failed", error = "配方无法读取，请重新编排"))
            return
        }
        val preferredChannel = storedRecipe.generationChannelPresetId?.let { presetId ->
            channelResolver.resolveOne(presetId, storedRecipe.generationChannelRequirements())
                ?: run {
                    dao.saveQueue(
                        row.copy(
                            status = "failed",
                            error = "原生成渠道不可用，请恢复该方案后重试"
                        )
                    )
                    return
                }
        }
        val selectedChannel = preferredChannel ?: channel
        val recipe = selectedChannel?.let {
            storedRecipe.copy(
                backend = it.resolved.label,
                generationChannelPresetId = it.presetId
            )
        } ?: storedRecipe
        dao.saveQueue(row.copy(status = "running", recipeJson = recipe.encode(), error = ""))
        try {
            val chapter = library.getChapter(bookId, row.chapterIndex)
                ?: error("原文章节已变化，请重新编排")
            val readable = ReadingScope.uptoProgress(book).readableText(
                row.chapterIndex,
                library.readChapterText(bookId, chapter)
            )
            require(readable.startsWith(row.sourceText)) { "正文或已读范围已变化，请重新编排这一章" }
            val billing = media.authorizeImageRequest(
                requestedSize = recipe.size,
                automation = true,
                resolved = selectedChannel?.resolved
            )
            val authorizedRecipe = recipe.copy(size = billing.effectiveSize)
            val generated = media.generateIllustration(
                bookId,
                row.chapterIndex,
                null,
                row.sourceText,
                authorizedRecipe.shot.text(),
                null,
                persist = false,
                recipe = authorizedRecipe,
                resolvedClient = selectedChannel?.resolved,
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
                            recipeJson = authorizedRecipe.encode(),
                            illustrationId = id,
                            error = ""
                        )
                    )
                }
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
        }
    }

    /** 只把失败项恢复为等待，已完成记录和插图保持不变。 */
    suspend fun retryFailed(bookId: Long) {
        check(active.add(bookId)) { "请先暂停当前队列" }
        try {
            val failedIds = database.withTransaction {
                val failed = dao.queue(bookId).filter { it.status == "failed" }
                if (failed.isNotEmpty()) {
                    dao.saveQueue(failed.map { it.copy(status = "pending", error = "") })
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
        dao.saveQueue(row.copy(status = "pending", error = ""))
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
}
