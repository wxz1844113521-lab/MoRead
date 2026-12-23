package com.mozhi.reader.core.illustrationv2.host

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.client.BackgroundLlmGate
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.illustrationv2.CharacterSnapshot
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.illustrationv2.inputIssues
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.ReferenceKind
import com.mozhi.reader.ai.media.ReferenceSpec
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.illustration.automation.ChapterImagePriorityGate
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.vision.StoryLookStore
import com.mozhi.reader.core.media.IllustrationExecutionSettingsStore
import com.mozhi.reader.core.retrieval.ReadingScope
import com.mozhi.reader.feature.illustrationautomation.PipelineRunResult
import com.mozhi.reader.feature.illustrationautomation.PipelineTaskAction
import com.mozhi.reader.feature.illustrationautomation.runAutomationPipeline
import java.io.File
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class V1399NsfwCharacterAndPipelineTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun buildHostCharactersDropsWardrobeOnlyLockedAndSoftLooksInNsfwMode() {
        val storyLooks = StoryLookStore(File(tmp.newFolder(), "story-looks.json"))
        val entities = listOf(
            NovelWorkbenchCharacterEntity(
                bookId = 1L, characterKey = "locked-cloth-only", name = "甲",
                appearance = "white dress, pleated skirt",
                confirmed = true, appearanceLocked = true, sinceChapter = 0, updatedAt = 1L
            ),
            NovelWorkbenchCharacterEntity(
                bookId = 1L, characterKey = "locked-valid", name = "乙",
                appearance = "silver hair, blue eyes, white dress",
                confirmed = true, appearanceLocked = true, sinceChapter = 0, updatedAt = 1L
            ),
            NovelWorkbenchCharacterEntity(
                bookId = 1L, characterKey = "soft-cloth-only", name = "丙",
                appearance = "white dress, pleated skirt",
                confirmed = true, appearanceLocked = false, sinceChapter = 0, updatedAt = 1L
            ),
            NovelWorkbenchCharacterEntity(
                bookId = 1L, characterKey = "soft-valid", name = "丁",
                appearance = "black hair, amber eyes, school uniform",
                confirmed = true, appearanceLocked = false, sinceChapter = 0, updatedAt = 1L
            )
        )
        val looks = listOf(
            LookSpec("l1", "locked-cloth-only", "甲", 0, natural = "white dress, pleated skirt", tags = "white dress, pleated skirt"),
            LookSpec("l2", "locked-valid", "乙", 0, natural = "silver hair, blue eyes, white dress", tags = "silver hair, blue eyes, white dress")
        )
        val scope = ReadingScope.upto(5, Int.MAX_VALUE)

        val result = buildHostCharacters(
            bookId = 1L,
            chapterIndex = 5,
            entities = entities,
            looks = looks,
            scope = scope,
            includeSoftCharacters = true,
            storyLooks = storyLooks,
            isNsfw = true
        )

        val keys = result.map { it.key }.toSet()
        assertFalse("locked wardrobe-only must be dropped", "locked-cloth-only" in keys)
        assertFalse("soft wardrobe-only must be dropped", "soft-cloth-only" in keys)
        assertTrue("locked-valid" in keys)
        assertTrue("soft-valid" in keys)
        assertTrue(result.all { ch -> ch.appearances.all { it.natural.isNotBlank() || it.tags.isNotBlank() } })
    }

    @Test
    fun applyNsfwSnapshotDropsEmptyCharactersAndSyncedReferencesWithoutInvalidIssues() {
        val hashA = "a".repeat(64)
        val hashB = "b".repeat(64)
        val hashStyle = "c".repeat(64)
        val passage = SelectedPassage("p1", 147, 0, 10, "0123456789", "anchor-148")
        val input = GenerationSessionInput(
            bookId = 9L,
            chapterIndex = 147,
            stableAnchor = "anchor-148",
            passages = listOf(passage),
            bodyHash = "body-hash",
            authorizedChapterIndexes = setOf(147, 1),
            authorizedEndOffsets = mapOf(147 to 10, 1 to 100),
            characterSnapshot = listOf(
                CharacterSnapshot("cloth-only", "路人甲", "white dress, pleated skirt", "coat", 1, 10),
                CharacterSnapshot("keep-me", "纱雾", "silver hair, blue eyes, white dress", "uniform", 1, 20)
            ),
            lore = LoreSnapshot(fingerprint = "lore-fp"),
            recipe = ImageRecipe(
                style = StyleSpec(referenceIds = listOf("ref-style")),
                cast = listOf(
                    LookSpec("l1", "cloth-only", "路人甲", 1, natural = "white dress, pleated skirt", tags = "white dress", referenceIds = listOf("ref-a")),
                    LookSpec("l2", "keep-me", "纱雾", 1, natural = "silver hair, blue eyes, white dress", tags = "silver hair, blue eyes, pleated skirt", referenceIds = listOf("ref-b"))
                ),
                references = listOf(
                    ReferenceSpec("ref-a", ReferenceKind.CHARACTER, characterKey = "cloth-only"),
                    ReferenceSpec("ref-b", ReferenceKind.CHARACTER, characterKey = "keep-me"),
                    ReferenceSpec("ref-style", ReferenceKind.STYLE, characterKey = null)
                ),
                referenceVersions = mapOf(
                    "ref-a" to hashA,
                    "ref-b" to hashB,
                    "ref-style" to hashStyle
                )
            ),
            schemeId = "nai",
            configFingerprint = "cfg-fp",
            fullChapterAuthorized = true,
            director = DirectorPresetSnapshot(systemPrompt = "director prompt", negativePrompt = "nsfw, bad anatomy")
        )

        val cleaned = ChapterNsfwRoutingSupport.applyNsfwSnapshot(input, isNsfw = true)

        assertEquals(listOf("keep-me"), cleaned.characterSnapshot.map { it.key })
        assertEquals(listOf("keep-me"), cleaned.recipe.cast.map { it.characterKey })
        assertEquals(setOf("ref-b", "ref-style"), cleaned.recipe.references.map { it.assetId }.toSet())
        assertEquals(setOf("ref-b", "ref-style"), cleaned.recipe.referenceVersions.keys)
        assertTrue(cleaned.recipe.nsfw)
        assertFalse(cleaned.characterSnapshot.single().appearance.contains("white dress"))
        assertTrue("Expected zero blocking issues, got ${inputIssues(cleaned)}", inputIssues(cleaned).isEmpty())
    }

    @Test
    fun executionSettingsStorePersistsAndClampsPlanningConcurrency() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val file = File(tmp.newFolder(), "exec.preferences_pb")
            val dataStore = PreferenceDataStoreFactory.create(scope = scope) { file }
            val store = IllustrationExecutionSettingsStore(dataStore)

            assertEquals(1, store.current().planningConcurrency)

            store.setPlanningConcurrency(2)
            assertEquals(2, store.current().planningConcurrency)

            store.setPlanningConcurrency(9)
            assertEquals(2, store.current().planningConcurrency)

            store.setPlanningConcurrency(0)
            assertEquals(1, store.current().planningConcurrency)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun backgroundLlmGateSupportsDualConcurrencyWithSharedBackoff() = runBlocking {
        var now = 0L
        val gate = BackgroundLlmGate.forTest(
            nowMillis = { now },
            sleeper = { now += it },
            baseCooldownMillis = 0L
        )
        val firstEntered = CompletableDeferred<Unit>()
        val secondEntered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)

        val jobs = List(3) { idx ->
            launch(Dispatchers.Default) {
                gate.runWithConcurrency(maxConcurrency = 2) {
                    val cur = active.incrementAndGet()
                    maxActive.updateAndGet { maxOf(it, cur) }
                    if (idx == 0) firstEntered.complete(Unit)
                    if (idx == 1) secondEntered.complete(Unit)
                    release.await()
                    active.decrementAndGet()
                }
            }
        }
        firstEntered.await()
        secondEntered.await()
        delay(20)
        assertEquals("Exactly 2 concurrent calls allowed", 2, active.get())
        release.complete(Unit)
        jobs.joinAll()
        assertEquals(2, maxActive.get())

        val error = runCatching {
            gate.runWithConcurrency(2) { throw AiClientException.Http(503, "busy") }
        }.exceptionOrNull()
        assertTrue(error is AiClientException.Http)
        assertEquals(1, gate.transientFailureCount)
        assertTrue(gate.nextAllowedAt > now)
    }

    @Test
    fun chapterImagePriorityGateAlwaysPrioritizesCurrentOverPregenerate() = runBlocking {
        val gate = ChapterImagePriorityGate()
        val holderEntered = CompletableDeferred<Unit>()
        val releaseHolder = CompletableDeferred<Unit>()
        val order = Collections.synchronizedList(mutableListOf<String>())

        val holder = launch(Dispatchers.Default) {
            gate.withPermit(maxPermits = 1, isCurrentOrigin = false, chapterIndex = 149) {
                holderEntered.complete(Unit)
                releaseHolder.await()
            }
        }
        holderEntered.await()

        val pregen150 = launch(Dispatchers.Default) {
            gate.withPermit(maxPermits = 1, isCurrentOrigin = false, chapterIndex = 150) {
                order += "pregen-150"
            }
        }
        val pregen149 = launch(Dispatchers.Default) {
            gate.withPermit(maxPermits = 1, isCurrentOrigin = false, chapterIndex = 149) {
                order += "pregen-149"
            }
        }
        val cancelledWaiter = launch(Dispatchers.Default) {
            try {
                gate.withPermit(maxPermits = 1, isCurrentOrigin = true, chapterIndex = 147) {
                    order += "cancelled-147"
                }
            } catch (_: CancellationException) {
                // Expected
            }
        }
        val current148 = launch(Dispatchers.Default) {
            gate.withPermit(maxPermits = 1, isCurrentOrigin = true, chapterIndex = 148) {
                order += "current-148"
            }
        }

        delay(40)
        cancelledWaiter.cancel()
        cancelledWaiter.join()
        delay(20)
        releaseHolder.complete(Unit)
        listOf(holder, pregen150, pregen149, current148).joinAll()

        assertEquals(listOf("current-148", "pregen-149", "pregen-150"), order)
        assertEquals(0, gate.activePermits)
    }

    @Test
    fun pipelineOverlapsChapter149PlanningWhileChapter148Draws() = runBlocking {
        val tasks = mutableListOf(
            task("t148", 147, IllustrationAutomationTask.Origin.CURRENT),
            task("t149", 148, IllustrationAutomationTask.Origin.PREGENERATE),
            task("t150", 149, IllustrationAutomationTask.Origin.PREGENERATE)
        )
        val ch148Drawing = CompletableDeferred<Unit>()
        val ch149PlanStarted = CompletableDeferred<Unit>()
        val release148Drawing = CompletableDeferred<Unit>()
        val cleared = CopyOnWriteArrayList<Int>()
        val events = Collections.synchronizedList(mutableListOf<String>())
        val activeChapters = AtomicInteger(0)
        val maxActiveChapters = AtomicInteger(0)

        val result = runAutomationPipeline(
            bookId = 1L,
            planningConcurrency = 1,
            loadTasks = { synchronized(tasks) { tasks.toList() } },
            isPolicyEnabled = { true },
            prepareTask = { it },
            disablePolicyIfQueued = {},
            runTask = { item, onPlanningCompleted ->
                val cur = activeChapters.incrementAndGet()
                maxActiveChapters.updateAndGet { maxOf(it, cur) }
                try {
                    events += "plan-start:${item.chapterIndex}"
                    if (item.chapterIndex == 148) {
                        ch149PlanStarted.complete(Unit)
                        release148Drawing.complete(Unit)
                    }
                    onPlanningCompleted()
                    if (item.chapterIndex == 147) {
                        ch148Drawing.complete(Unit)
                        release148Drawing.await()
                    }
                    events += "done:${item.chapterIndex}"
                    synchronized(tasks) {
                        val idx = tasks.indexOfFirst { it.id == item.id }
                        if (idx >= 0) tasks[idx] = tasks[idx].copy(status = IllustrationAutomationTask.Status.COMPLETED)
                    }
                    PipelineTaskAction.COMPLETED
                } finally {
                    activeChapters.decrementAndGet()
                }
            },
            clearLiveProgress = { _, chapter -> cleared += chapter }
        )

        assertEquals(PipelineRunResult.SUCCESS, result)
        assertEquals(listOf(147, 148, 149), cleared.sorted())
        assertTrue("maxActive=$maxActiveChapters must be <= 2", maxActiveChapters.get() <= 2)
        val plan149Idx = events.indexOf("plan-start:148")
        val done148Idx = events.indexOf("done:147")
        assertTrue("149 must start planning before 148 finishes drawing: $events", plan149Idx in 0 until done148Idx)
    }

    @Test
    fun pipelineAllowsTwoChaptersPlanningSimultaneouslyWhenConcurrencyIs2() = runBlocking {
        val tasks = mutableListOf(
            task("t148", 147, IllustrationAutomationTask.Origin.CURRENT),
            task("t149", 148, IllustrationAutomationTask.Origin.PREGENERATE)
        )
        val ch148Entered = CompletableDeferred<Unit>()
        val ch149Entered = CompletableDeferred<Unit>()
        val releaseBoth = CompletableDeferred<Unit>()
        val bothOverlap = CompletableDeferred<Boolean>()

        val runner = launch(Dispatchers.Default) {
            val res = runAutomationPipeline(
                bookId = 1L,
                planningConcurrency = 2,
                loadTasks = { synchronized(tasks) { tasks.toList() } },
                isPolicyEnabled = { true },
                prepareTask = { it },
                disablePolicyIfQueued = {},
                runTask = { item, onPlanningCompleted ->
                    if (item.chapterIndex == 147) ch148Entered.complete(Unit)
                    if (item.chapterIndex == 148) ch149Entered.complete(Unit)
                    releaseBoth.await()
                    onPlanningCompleted()
                    synchronized(tasks) {
                        val idx = tasks.indexOfFirst { it.id == item.id }
                        if (idx >= 0) tasks[idx] = tasks[idx].copy(status = IllustrationAutomationTask.Status.COMPLETED)
                    }
                    PipelineTaskAction.COMPLETED
                },
                clearLiveProgress = { _, _ -> }
            )
            assertEquals(PipelineRunResult.SUCCESS, res)
        }

        ch148Entered.await()
        ch149Entered.await()
        bothOverlap.complete(true)
        releaseBoth.complete(Unit)
        runner.join()
        assertTrue(bothOverlap.await())
    }

    @Test
    fun pipelineSkipsBarrierChapterAndContinuesLaterQueuedChapters() = runBlocking {
        val tasks = mutableListOf(
            task("t1", 0, IllustrationAutomationTask.Origin.CURRENT, status = IllustrationAutomationTask.Status.FAILED),
            task("t2", 1, IllustrationAutomationTask.Origin.PREGENERATE)
        )
        val started = mutableListOf<Int>()
        val result = runAutomationPipeline(
            bookId = 1L,
            planningConcurrency = 2,
            loadTasks = { synchronized(tasks) { tasks.toList() } },
            isPolicyEnabled = { true },
            prepareTask = { it },
            disablePolicyIfQueued = {},
            runTask = { item, onPlanningCompleted ->
                started += item.chapterIndex
                onPlanningCompleted()
                synchronized(tasks) {
                    val idx = tasks.indexOfFirst { it.id == item.id }
                    if (idx >= 0) tasks[idx] = tasks[idx].copy(status = IllustrationAutomationTask.Status.COMPLETED)
                }
                PipelineTaskAction.COMPLETED
            },
            clearLiveProgress = { _, _ -> }
        )
        assertEquals(PipelineRunResult.SUCCESS, result)
        assertEquals("Failed chapter must be skipped without blocking queued chapter 1", listOf(1), started)
    }

    private fun task(
        id: String,
        chapterIndex: Int,
        origin: IllustrationAutomationTask.Origin,
        status: IllustrationAutomationTask.Status = IllustrationAutomationTask.Status.QUEUED
    ) = IllustrationAutomationTask(
        id = id,
        bookId = 1L,
        chapterIndex = chapterIndex,
        sourceFingerprint = "fp-$chapterIndex",
        mode = IllustrationAutomationMode.IMMERSIVE,
        origin = origin,
        status = status,
        createdAt = chapterIndex.toLong(),
        updatedAt = chapterIndex.toLong()
    )
}
