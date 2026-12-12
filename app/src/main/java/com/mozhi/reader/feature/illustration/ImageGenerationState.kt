package com.mozhi.reader.feature.illustration

import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ImageGenerationPhase
import com.mozhi.reader.ai.media.ImageGenerationEvent
import com.mozhi.reader.ai.media.ImageGenerationFailure
import com.mozhi.reader.ai.media.ImageGenerationTrace
import com.mozhi.reader.ai.media.record
import com.mozhi.reader.core.database.entity.IllustrationEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

enum class GenerationStage {
    Preparing, Requesting, Persisting, Finished
}

enum class GenerationSlotStatus {
    Pending, Running, Succeeded, Failed, Cancelled
}

data class GenerationSlot(
    val index: Int,
    val recipe: ImageRecipe,
    val status: GenerationSlotStatus = GenerationSlotStatus.Pending,
    val candidate: IllustrationEntity? = null,
    val error: String = "",
    /** 本槽位绑定的命名方案；null 表示当前渠道或旧配方。 */
    val presetId: String? = null,
    val channelName: String = "",
    val backend: String = "",
    val trace: ImageGenerationTrace = ImageGenerationTrace(),
    val execution: StudioSlotExecution? = null
)

/** Runtime context on the existing slot. Credentials and image bytes are never persisted here. */
data class StudioSlotExecution(
    val bookId: Long, val chapterIndex: Int, val charOffset: Int?, val source: String, val anchor: String,
    val inputImagePath: String?, val advice: String,
    val resolved: com.mozhi.reader.ai.client.ResolvedImageGeneration
)

data class GenerationProgress(
    val stage: GenerationStage = GenerationStage.Preparing,
    val slots: List<GenerationSlot> = emptyList(),
    val currentSlot: Int? = null,
    val preparationTrace: ImageGenerationTrace = ImageGenerationTrace()
) {
    val total: Int get() = slots.size
    val succeeded: Int get() = slots.count { it.status == GenerationSlotStatus.Succeeded }
    val failed: Int get() = slots.count { it.status == GenerationSlotStatus.Failed }
    val pending: Int get() = slots.count { it.status == GenerationSlotStatus.Pending }
    val running: Int get() = slots.count { it.status == GenerationSlotStatus.Running }
    val waiting: Int get() = pending
    val completed: Int get() = succeeded + failed
    val fraction: Float get() = if (total == 0) 0f else completed.toFloat() / total
    val failedIndices: List<Int> get() = slots.filter { it.status == GenerationSlotStatus.Failed }.map { it.index }
    val inFlight: Boolean get() = slots.any {
        it.status == GenerationSlotStatus.Running || it.status == GenerationSlotStatus.Pending
    }
}

object ImageGenerationStateMachine {
    fun prepare(recipes: List<ImageRecipe>): GenerationProgress =
        GenerationProgress(
            stage = GenerationStage.Preparing,
            slots = recipes.mapIndexed { index, recipe -> GenerationSlot(index, recipe) }
        )

    fun phase(progress: GenerationProgress, index: Int?, phase: ImageGenerationPhase): GenerationProgress {
        val now = System.currentTimeMillis()
        return if (index == null) progress.copy(preparationTrace = progress.preparationTrace
            .let { if (it.current == null) it.start(now) else it }.phase(phase, now))
        else progress.copy(slots = progress.slots.map { slot ->
            if (slot.index == index) slot.copy(trace = slot.trace
                .let { if (it.current == null) it.start(now) else it }.phase(phase, now)) else slot
        })
    }

    fun finishTrace(progress: GenerationProgress, index: Int?, error: String = "", cancelled: Boolean = false,
        failure: ImageGenerationFailure? = null): GenerationProgress =
        if (index == null) progress.copy(preparationTrace = progress.preparationTrace.finish(error, cancelled, failure = failure))
        else progress.copy(slots = progress.slots.map { slot ->
            if (slot.index == index) slot.copy(trace = slot.trace.finish(error, cancelled, failure = failure)) else slot
        })

    fun record(progress: GenerationProgress, index: Int?, event: ImageGenerationEvent): GenerationProgress =
        if (index == null) progress.copy(preparationTrace = progress.preparationTrace.record(event))
        else progress.copy(slots = progress.slots.map { slot ->
            if (slot.index == index) slot.copy(trace = slot.trace.record(event)) else slot
        })

    fun requesting(progress: GenerationProgress, index: Int, stage: GenerationStage): GenerationProgress =
        progress.copy(
            // 并发槽位共用同一张阶段卡；最后一次持久化回调不能把“请求中”倒退成“写入中”。
            stage = if (progress.stage == GenerationStage.Persisting) GenerationStage.Persisting else stage,
            currentSlot = index,
            slots = progress.slots.map { slot ->
                if (slot.index == index) slot.copy(
                    status = GenerationSlotStatus.Running,
                    error = "",
                    trace = slot.trace.let { trace ->
                        if (trace.current == null || trace.current?.endedAt != null) trace.start() else trace
                    }.phase(ImageGenerationPhase.Preparing)
                ) else slot
            }
        )

    /** 在请求发出前把渠道快照绑定到槽位，后续单张重试不会漂移到新启用的方案。 */
    fun bindChannel(
        progress: GenerationProgress,
        index: Int,
        presetId: String?,
        channelName: String,
        backend: String
    ): GenerationProgress = progress.copy(
        slots = progress.slots.map { slot ->
            if (slot.index == index) slot.copy(
                presetId = presetId,
                channelName = channelName,
                backend = backend
            ) else slot
        }
    )

    fun persisted(progress: GenerationProgress, index: Int): GenerationProgress =
        phase(progress, index, ImageGenerationPhase.Persisting)
            .copy(stage = GenerationStage.Persisting, currentSlot = index)

    fun succeeded(
        progress: GenerationProgress,
        index: Int,
        candidate: IllustrationEntity
    ): GenerationProgress = progress.copy(
        slots = progress.slots.map { slot ->
            if (slot.index == index) slot.copy(
                status = GenerationSlotStatus.Succeeded,
                candidate = candidate,
                error = "",
                trace = slot.trace.finish()
            ) else slot
        }
    )

    fun failed(
        progress: GenerationProgress,
        index: Int,
        message: String,
        failure: ImageGenerationFailure? = null
    ): GenerationProgress = progress.copy(
        slots = progress.slots.map { slot ->
            if (slot.index == index) slot.copy(
                status = GenerationSlotStatus.Failed,
                candidate = null,
                error = message,
                trace = slot.trace.finish(error = message, failure = failure)
            ) else slot
        }
    )

    fun finished(progress: GenerationProgress): GenerationProgress =
        progress.copy(stage = GenerationStage.Finished, currentSlot = null)

    fun cancelUnfinished(progress: GenerationProgress): GenerationProgress = progress.copy(
        stage = GenerationStage.Finished,
        currentSlot = null,
        preparationTrace = progress.preparationTrace.let {
            if (it.current?.endedAt == null) it.finish(cancelled = true) else it
        },
        slots = progress.slots.map { slot ->
            if (slot.status == GenerationSlotStatus.Pending || slot.status == GenerationSlotStatus.Running) {
                slot.copy(status = GenerationSlotStatus.Cancelled, trace = slot.trace.finish(cancelled = true))
            } else {
                slot
            }
        }
    )

    fun retry(progress: GenerationProgress, index: Int): GenerationProgress? {
        val slot = progress.slots.getOrNull(index) ?: return null
        if (slot.status != GenerationSlotStatus.Failed) return null
        return requesting(progress, index, GenerationStage.Preparing)
    }
}

/**
 * 有界并发执行独立槽位。单个任务失败会转成 [Result.failure]，其余槽位继续；
 * 协程取消仍向上传播，避免把用户主动取消误记成供应商失败。
 */
internal suspend fun <T, R> dispatchGenerationSlots(
    items: List<T>,
    maxConcurrency: Int,
    laneKey: (T) -> String? = { null },
    block: suspend (T) -> R
): List<Result<R>> {
    val semaphore = Semaphore(maxConcurrency.coerceAtLeast(1))
    val lanes = items.mapNotNull(laneKey).distinct().associateWith { kotlinx.coroutines.sync.Mutex() }
    return supervisorScope {
        items.map { item ->
            async {
                val execute: suspend () -> Result<R> = { semaphore.withPermit {
                    currentCoroutineContext().ensureActive()
                    try {
                        Result.success(block(item))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Throwable) {
                        Result.failure(error)
                    }
                } }
                val lane = laneKey(item)?.let(lanes::get)
                if (lane == null) execute() else {
                    lane.lock()
                    try { execute() } finally { lane.unlock() }
                }
            }
        }.awaitAll()
    }
}

/** 稳定轮询渠道；当前方案排第一，槽位失败后重试仍按自己的原方案解析。 */
internal fun <I, C> distributeAcrossChannels(items: List<I>, channels: List<C>): List<C> {
    if (items.isEmpty() || channels.isEmpty()) return emptyList()
    return items.mapIndexed { index, _ -> channels[index % channels.size] }
}
