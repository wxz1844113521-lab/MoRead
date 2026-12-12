package com.mozhi.reader.ai.novel

import com.mozhi.reader.R
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.database.dao.NovelWorkbenchDao
import com.mozhi.reader.core.database.entity.NovelWorkbenchTaskEntity
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.media.ImagePurpose
import com.mozhi.reader.core.retrieval.ReadingScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Observes the existing request; task.status remains the queue's source of truth. */
internal class WorkbenchImageExecution(
    private val dao: NovelWorkbenchDao,
    private val library: LibraryRepository,
    private val media: AiMediaGenerationService,
    private val consistency: ImageConsistencyRepository,
    private val channels: ImageGenerationChannelResolver,
    private val edits: Mutex,
    private val now: () -> Long,
    private val text: (Int) -> String
) {
    suspend fun execute(task: NovelWorkbenchTaskEntity, channel: ImageGenerationChannel?, automaticRouting: Boolean?) {
        var imageRequestStarted = false
        suspend fun update(change: (NovelWorkbenchTaskEntity) -> NovelWorkbenchTaskEntity) = edits.withLock {
            val latest = dao.task(task.id)?.takeIf { it.status == "RUNNING" } ?: return@withLock false
            dao.saveTask(change(latest).copy(updatedAt = now()))
            true
        }
        suspend fun fail(status: String, message: String, cancelled: Boolean = false, recordError: String = message) = withContext(NonCancellable) {
            update { it.withGenerationTrace(it.generationTrace().finish(recordError, cancelled, now()))
                .copy(status = status, error = message) }
        }
        try {
            val started = withContext(NonCancellable) {
                update { it.withGenerationTrace(it.generationTrace().start(now()).phase(ImageGenerationPhase.Preparing, now())) }
            }
            if (!started) return
            currentCoroutineContext().ensureActive()
            val book = library.getBook(task.bookId)?.takeIf { it.removedAt == 0L } ?: error(text(R.string.wb_book_missing))
            require(library.bookTextRevision(book.id) == task.sourceRevision) { text(R.string.wb_source_changed) }
            val requestSnapshot = GenerationRequestSnapshot.decode(task.requestSnapshotJson)
            val stored = requestSnapshot?.channels?.let { it.getOrNull(requestSnapshot.channelSlot % it.size.coerceAtLeast(1)) }?.recipe
                ?: ImageRecipeCodec.decode(task.recipeJson)
            val selected = if (requestSnapshot != null) {
                channels.resolveSnapshot(requestSnapshot, requestSnapshot.channelSlot) ?: throw WorkbenchConfigurationChanged()
            } else channel ?: error(text(R.string.wb_channel_missing))
            if (requestSnapshot != null && requestSnapshot.referenceVersions.isNotEmpty() &&
                runCatching { consistency.referenceVersions(requestSnapshot.recipe) }.getOrNull() != requestSnapshot.referenceVersions)
                throw WorkbenchConfigurationChanged()
            val purpose = ImagePurpose.fromTask(task.kind)
            val useAutomaticRouting = automaticRouting ?: stored?.automaticRouting ?: false
            val look = dao.characters(task.bookId).firstOrNull { it.characterKey == task.assetKey && it.confirmed }
            val recipe = stored?.copy(
                backend = if (useAutomaticRouting) selected.resolved.label else stored.backend,
                generationChannelPresetId = if (useAutomaticRouting) selected.presetId else stored.generationChannelPresetId ?: selected.presetId,
                purpose = purpose, automaticRouting = useAutomaticRouting
            ) ?: ImageRecipe(style = consistency.style(task.bookId),
                cast = if (task.kind == "SPRITE" && look != null) listOf(consistency.translateLook(
                    LookSpec(look.characterKey, look.characterKey, look.name, look.sinceChapter, look.appearance))) else emptyList(),
                shot = ShotSpec(action = task.prompt), seed = kotlin.random.Random.nextLong(0x1_0000_0000L),
                size = if (task.kind == "SPRITE") "832x1216" else "1216x832", backend = selected.resolved.label,
                generationChannelPresetId = selected.presetId, purpose = purpose, automaticRouting = useAutomaticRouting)
            val model = selected.resolved.settings?.model.orEmpty()
            update { it.withGenerationTrace(it.generationTrace().bindChannel(selected.name, model))
                .copy(channelName = selected.name) }
            val decision = media.authorizeImageRequest(recipe.size, automation = requestSnapshot == null,
                allowPaidRequest = requestSnapshot?.billingConfirmed == true, resolved = selected.resolved)
            update { it.copy(recipeJson = recipe.copy(size = decision.effectiveSize).encode()) }
            imageRequestStarted = true
            val generated = withImageGenerationObserver(onEvent = { event ->
                update { latest ->
                    val trace = latest.generationTrace()
                    val recorded = if (event is ImageGenerationEvent.Request && event.frozenRecipe != null && requestSnapshot != null) {
                        val slot = requestSnapshot.channelSlot % requestSnapshot.channels.size.coerceAtLeast(1)
                        val frozen = event.frozenRecipe
                        latest.copy(recipeJson = frozen.encode(), requestSnapshotJson = requestSnapshot.copy(recipe = frozen,
                            channels = requestSnapshot.channels.mapIndexed { i, lane -> if (i == slot) lane.copy(recipe = frozen) else lane },
                            editPromptResolved = true).encode())
                    } else latest
                    recorded.withGenerationTrace(when (event) {
                        is ImageGenerationEvent.Phase -> trace.phase(event.phase, now())
                        is ImageGenerationEvent.Channel -> trace.bindChannel(selected.name, event.model)
                        is ImageGenerationEvent.Request -> trace.requestAudit(event.audit)
                        is ImageGenerationEvent.Serialized -> trace.wireAudit(event.audit)
                    })
                }
            }) {
                media.generateIllustration(task.bookId,
                    task.chapterIndex.takeIf { task.kind in setOf("CG", "INLINE") }, task.charOffset.takeIf { task.kind in setOf("CG", "INLINE") },
                    task.sourceText, task.prompt, null, persist = false, recipe = recipe.copy(size = decision.effectiveSize),
                    resolvedClient = selected.resolved, authorizedScope = ReadingScope.upto(task.chapterIndex, task.scopeEnd),
                    automation = requestSnapshot == null, allowPaidRequest = requestSnapshot?.billingConfirmed == true,
                    inputImagePath = requestSnapshot?.inputImagePath, imageEditAdvice = requestSnapshot?.takeUnless { it.editPromptResolved }?.imageEditAdvice.orEmpty(),
                    beforePaidRequest = { library.getBook(book.id)?.removedAt == 0L && library.bookTextRevision(book.id) == task.sourceRevision })
            }
            withContext(NonCancellable) {
                update { it.withGenerationTrace(it.generationTrace().finish(now = now()))
                    .copy(status = "REVIEW", candidateJson = WorkbenchCandidate.from(generated).encode(), error = "") }
            }
        } catch (_: WorkbenchConfigurationChanged) {
            fail("BLOCKED", text(R.string.wb_config_changed))
        } catch (cancelled: CancellationException) {
            fail("UNKNOWN", text(R.string.wb_unknown_hint), cancelled = true)
            throw cancelled
        } catch (error: Exception) {
            val unknown = imageRequestStarted && isWorkbenchRequestOutcomeUnknown(error)
            val detail = error.message.orEmpty().ifBlank { error.javaClass.simpleName }.take(500)
            fail(if (unknown) "UNKNOWN" else "FAILED", if (unknown) text(R.string.wb_unknown_hint) else detail, recordError = detail)
        }
    }
}
