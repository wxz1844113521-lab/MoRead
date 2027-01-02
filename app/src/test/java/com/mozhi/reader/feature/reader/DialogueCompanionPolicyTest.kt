package com.mozhi.reader.feature.reader

import com.mozhi.reader.ai.audiobook.AudiobookSegmentKind
import com.mozhi.reader.ai.audiobook.DraftAudiobookSegment
import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.database.entity.AudiobookSegmentEntity
import com.mozhi.reader.core.datastore.PageMode
import com.mozhi.reader.core.library.AudiobookRoleKind
import com.mozhi.reader.core.speech.DialogueCompanionMode
import com.mozhi.reader.core.speech.DialogueCompanionSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DialogueCompanionPolicyTest {

    private fun unit(
        id: String,
        start: Int,
        end: Int,
        text: String,
        speaker: String? = "林晚",
        audioPath: String? = null,
        groupKey: String? = null,
        chapter: Int = 0
    ) = CompanionDialogueUnit(
        id = id,
        chapterIndex = chapter,
        startOffset = start,
        endOffset = end,
        text = text,
        speaker = speaker,
        audioPath = audioPath,
        groupKey = groupKey,
        spanRanges = listOf(start until end)
    )

    private class FakeCompanionSpeaker : DialogueCompanionSpeaker {
        val playedIds = mutableListOf<String>()
        var stopCount = 0
        var activeDeferred: CompletableDeferred<Boolean>? = null
        var autoComplete = true

        override suspend fun playUnit(
            bookId: Long,
            unit: CompanionDialogueUnit,
            shouldContinue: () -> Boolean,
            onPlaying: () -> Unit
        ): Boolean {
            if (!shouldContinue()) return false
            playedIds += unit.id
            onPlaying()
            if (autoComplete) return true
            val deferred = CompletableDeferred<Boolean>()
            activeDeferred = deferred
            return try {
                deferred.await()
            } finally {
                if (activeDeferred === deferred) activeDeferred = null
            }
        }

        override fun stopImmediate() {
            stopCount += 1
            activeDeferred?.cancel()
            activeDeferred = null
        }
    }

    @Test
    fun `paged auto follow schedules page queue in order and hides reading line`() {
        val policy = DialogueCompanionPolicy(pageDebounceMs = 320L)
        policy.onSettingsChanged(DialogueCompanionMode.AUTO_FOLLOW, PageMode.PAGINATED)
        val snap = policy.snapshot()
        assertTrue(snap.showDottedUnderlines)
        assertFalse(snap.showReadingLine)

        val u1 = unit("u1", 10, 20, "「你来了。」")
        val u2 = unit("u2", 30, 42, "「等很久了。」")
        val action = policy.onPageEntered("0:0:0", listOf(u2, u1))

        assertTrue(action is DialogueCompanionAction.SchedulePageAutoPlay)
        val scheduled = action as DialogueCompanionAction.SchedulePageAutoPlay
        assertEquals(320L, scheduled.debounceMs)
        assertEquals(listOf("ch0:10-20", "ch0:30-42"), scheduled.queue.map { it.id })
    }

    @Test
    fun `fast page flips debounce invalid synthesis and only play settled page`() = runTest {
        val speaker = FakeCompanionSpeaker()
        val controller = DialogueCompanionController(
            scope = this,
            speaker = speaker,
            policy = DialogueCompanionPolicy(pageDebounceMs = 320L)
        )
        controller.bindBook(1L)
        controller.updateSettings(DialogueCompanionMode.AUTO_FOLLOW, PageMode.PAGINATED, 0.45f)

        val p1 = listOf(unit("p1", 0, 8, "「第一页。」"))
        val p2 = listOf(unit("p2", 100, 108, "「第二页。」"))
        val p3 = listOf(unit("p3", 200, 208, "「第三页。」"))

        controller.onPageEntered("0:0:0", p1)
        advanceTimeBy(150L)
        controller.onPageEntered("0:1:100", p2)
        advanceTimeBy(150L)
        controller.onPageEntered("0:2:200", p3)

        // Before 320ms on page 3, nothing should have been synthesized.
        advanceTimeBy(300L)
        runCurrent()
        assertTrue(speaker.playedIds.isEmpty())

        // After settling on page 3, only page 3 plays.
        advanceTimeBy(25L)
        runCurrent()
        assertEquals(listOf("ch0:200-208"), speaker.playedIds)
    }

    @Test
    fun `turning page early cancels active playback and clears old queue`() = runTest {
        val speaker = FakeCompanionSpeaker().apply { autoComplete = false }
        val controller = DialogueCompanionController(
            scope = this,
            speaker = speaker,
            policy = DialogueCompanionPolicy(pageDebounceMs = 320L)
        )
        controller.bindBook(1L)
        controller.updateSettings(DialogueCompanionMode.AUTO_FOLLOW, PageMode.PAGINATED, 0.45f)

        val oldPage = listOf(
            unit("old1", 0, 8, "「上一页第一句。」"),
            unit("old2", 10, 18, "「上一页第二句。」")
        )
        controller.onPageEntered("0:0:0", oldPage)
        advanceTimeBy(320L)
        runCurrent()
        assertEquals(listOf("ch0:0-8"), speaker.playedIds)

        val stopsBefore = speaker.stopCount
        val newPage = listOf(unit("new1", 50, 58, "「新页台词。」"))
        controller.onPageEntered("0:1:50", newPage)
        runCurrent()
        assertTrue(speaker.stopCount > stopsBefore)

        speaker.autoComplete = true
        advanceTimeBy(320L)
        runCurrent()
        assertEquals(listOf("ch0:0-8", "ch0:50-58"), speaker.playedIds)
    }

    @Test
    fun `scroll auto follow shows reading line triggers above line ignores rollback and drains bottom`() {
        val policy = DialogueCompanionPolicy()
        policy.onSettingsChanged(DialogueCompanionMode.AUTO_FOLLOW, PageMode.SCROLL, 0.45f)
        val snap = policy.snapshot()
        assertTrue(snap.showDottedUnderlines)
        assertTrue(snap.showReadingLine)

        val d1 = unit("d1", 0, 8, "「第一句。」")
        val d2 = unit("d2", 20, 28, "「第二句。」")
        val d3 = unit("d3", 40, 48, "「第三句。」")
        val readingLineY = 450f

        // All below reading line -> quiet.
        val noneAction = policy.onScrollEvaluated(
            visible = listOf(
                CompanionVisibleDialogue(d1, 500f, 540f),
                CompanionVisibleDialogue(d2, 620f, 660f)
            ),
            readingLineY = readingLineY,
            atBottom = false
        )
        assertEquals(DialogueCompanionAction.None, noneAction)

        // d1 crosses reading line -> plays d1.
        val firstTrigger = policy.onScrollEvaluated(
            visible = listOf(
                CompanionVisibleDialogue(d1, 410f, 450f),
                CompanionVisibleDialogue(d2, 560f, 600f)
            ),
            readingLineY = readingLineY,
            atBottom = false
        )
        assertTrue(firstTrigger is DialogueCompanionAction.PlayQueueNow)
        val g1 = (firstTrigger as DialogueCompanionAction.PlayQueueNow).generation
        assertEquals(listOf("ch0:0-8"), firstTrigger.queue.map { it.id })
        policy.onUnitStarted("ch0:0-8", g1, isSynthesizing = false)
        assertNull(policy.onUnitFinished("ch0:0-8", g1))

        // Scroll back up so d1 goes back below line and re-crosses -> must NOT repeat d1.
        val rollbackAction = policy.onScrollEvaluated(
            visible = listOf(
                CompanionVisibleDialogue(d1, 480f, 520f),
                CompanionVisibleDialogue(d2, 620f, 660f)
            ),
            readingLineY = readingLineY,
            atBottom = false
        )
        assertEquals(DialogueCompanionAction.None, rollbackAction)
        val recrossAction = policy.onScrollEvaluated(
            visible = listOf(
                CompanionVisibleDialogue(d1, 390f, 430f),
                CompanionVisibleDialogue(d2, 510f, 550f)
            ),
            readingLineY = readingLineY,
            atBottom = false
        )
        assertEquals(DialogueCompanionAction.None, recrossAction)

        // Reach bottom -> remaining visible dialogue (d2, d3) queues in order without repeating d1.
        val bottomAction = policy.onScrollEvaluated(
            visible = listOf(
                CompanionVisibleDialogue(d1, 100f, 140f),
                CompanionVisibleDialogue(d2, 520f, 560f),
                CompanionVisibleDialogue(d3, 680f, 720f)
            ),
            readingLineY = readingLineY,
            atBottom = true
        )
        assertTrue(bottomAction is DialogueCompanionAction.PlayQueueNow)
        assertEquals(
            listOf("ch0:20-28", "ch0:40-48"),
            (bottomAction as DialogueCompanionAction.PlayQueueNow).queue.map { it.id }
        )
    }

    @Test
    fun `manual tap in scroll auto follow reanchors without replaying earlier passed lines`() {
        val policy = DialogueCompanionPolicy()
        policy.onSettingsChanged(DialogueCompanionMode.AUTO_FOLLOW, PageMode.SCROLL, 0.45f)

        val d1 = unit("d1", 0, 8, "「前一句。」")
        val d2 = unit("d2", 20, 28, "「点中这一句。」")
        val d3 = unit("d3", 40, 48, "「后一句。」")

        val tapAction = policy.onUnitTapped(d2, listOf(d1, d2, d3))
        assertTrue(tapAction is DialogueCompanionAction.PlayQueueNow)
        val queue = (tapAction as DialogueCompanionAction.PlayQueueNow).queue
        assertEquals(listOf("ch0:20-28"), queue.map { it.id })
        policy.onUnitStarted("ch0:20-28", tapAction.generation, isSynthesizing = false)
        assertNull(policy.onUnitFinished("ch0:20-28", tapAction.generation))

        // Earlier d1 must not replay when evaluating scroll zone; only d3 triggers when crossing line.
        val afterTapScroll = policy.onScrollEvaluated(
            visible = listOf(
                CompanionVisibleDialogue(d1, 120f, 160f),
                CompanionVisibleDialogue(d2, 260f, 300f),
                CompanionVisibleDialogue(d3, 410f, 450f)
            ),
            readingLineY = 450f,
            atBottom = false
        )
        assertTrue(afterTapScroll is DialogueCompanionAction.PlayQueueNow)
        assertEquals(
            listOf("ch0:40-48"),
            (afterTapScroll as DialogueCompanionAction.PlayQueueNow).queue.map { it.id }
        )
    }

    @Test
    fun `tap dotted mode stays silent on page turns and scroll and toggles tap play pause`() {
        val policy = DialogueCompanionPolicy()
        policy.onSettingsChanged(DialogueCompanionMode.TAP_DOTTED, PageMode.PAGINATED)
        assertTrue(policy.snapshot().showDottedUnderlines)
        assertFalse(policy.snapshot().showReadingLine)

        val d1 = unit("d1", 0, 8, "「轻轻一点。」")
        assertEquals(DialogueCompanionAction.None, policy.onPageEntered("0:0:0", listOf(d1)))

        policy.onSettingsChanged(DialogueCompanionMode.TAP_DOTTED, PageMode.SCROLL)
        assertFalse(policy.snapshot().showReadingLine)
        assertEquals(
            DialogueCompanionAction.None,
            policy.onScrollEvaluated(listOf(CompanionVisibleDialogue(d1, 100f, 140f)), 450f, atBottom = true)
        )

        val firstTap = policy.onUnitTapped(d1, listOf(d1))
        assertTrue(firstTap is DialogueCompanionAction.PlaySingle)
        val gen = (firstTap as DialogueCompanionAction.PlaySingle).generation
        policy.onUnitStarted("ch0:0-8", gen, isSynthesizing = false)

        val secondTap = policy.onUnitTapped(d1, listOf(d1))
        assertTrue(secondTap is DialogueCompanionAction.StopCurrent)
        assertEquals("ch0:0-8", (secondTap as DialogueCompanionAction.StopCurrent).unitId)
    }

    @Test
    fun `narration interrupted dialogue sharing same audio deduplicates and triggers once`() {
        val part1 = unit("p1", 0, 7, "「等一下。」", audioPath = "/cache/seg_42.mp3")
        val part2 = unit("p2", 12, 18, "「我送你。」", audioPath = "/cache/seg_42.mp3")

        val merged = DialogueCompanionPolicy.deduplicateSharedAudioUnits(listOf(part1, part2))
        assertEquals(1, merged.size)
        assertEquals("audio:/cache/seg_42.mp3", merged.single().id)
        assertEquals(listOf(0 until 7, 12 until 18), merged.single().spanRanges)
        assertTrue(merged.single().containsOffset(3))
        assertTrue(merged.single().containsOffset(14))

        val policy = DialogueCompanionPolicy()
        policy.onSettingsChanged(DialogueCompanionMode.AUTO_FOLLOW, PageMode.SCROLL, 0.45f)

        val firstCross = policy.onScrollEvaluated(
            visible = listOf(
                CompanionVisibleDialogue(part1, 300f, 340f),
                CompanionVisibleDialogue(part2, 500f, 540f)
            ),
            readingLineY = 450f,
            atBottom = false
        )
        assertTrue(firstCross is DialogueCompanionAction.PlayQueueNow)
        val g = (firstCross as DialogueCompanionAction.PlayQueueNow).generation
        policy.onUnitStarted("audio:/cache/seg_42.mp3", g, isSynthesizing = false)
        assertNull(policy.onUnitFinished("audio:/cache/seg_42.mp3", g))

        // Second fragment crossing the reading line later must NOT trigger duplicate playback.
        val secondCross = policy.onScrollEvaluated(
            visible = listOf(CompanionVisibleDialogue(part2, 380f, 420f)),
            readingLineY = 450f,
            atBottom = false
        )
        assertEquals(DialogueCompanionAction.None, secondCross)
    }

    @Test
    fun `buildChapterDialogueUnits prefers audiobook segments and falls back to rules`() {
        val body = "「等一下。」她回过头。「我送你。」"
        val roles = listOf(
            AudiobookRoleEntity(id = 1L, bookId = 1L, name = "旁白", kind = AudiobookRoleKind.NARRATOR.name),
            AudiobookRoleEntity(id = 2L, bookId = 1L, name = "苏清", kind = AudiobookRoleKind.CHARACTER.name)
        )
        val segments = listOf(
            AudiobookSegmentEntity(id = 10L, bookId = 1L, chapterIndex = 0, startCharOffset = 0, endCharOffset = 6, roleId = 2L, audioPath = "/a/1.mp3"),
            AudiobookSegmentEntity(id = 11L, bookId = 1L, chapterIndex = 0, startCharOffset = 6, endCharOffset = 11, roleId = 1L),
            AudiobookSegmentEntity(id = 12L, bookId = 1L, chapterIndex = 0, startCharOffset = 11, endCharOffset = 17, roleId = 2L, audioPath = "/a/1.mp3")
        )
        val fromScript = DialogueCompanionPolicy.buildChapterDialogueUnits(0, body, segments, roles, emptyList())
        assertEquals(1, fromScript.size)
        assertEquals("苏清", fromScript.single().speaker)
        assertEquals("/a/1.mp3", fromScript.single().audioPath)
        assertEquals(listOf(0 until 6, 11 until 17), fromScript.single().spanRanges)

        val fallbackRules = listOf(
            DraftAudiobookSegment(0, 6, "苏清", AudiobookSegmentKind.DIALOGUE, 0.92f),
            DraftAudiobookSegment(6, 11, "旁白", AudiobookSegmentKind.NARRATION, 1f),
            DraftAudiobookSegment(11, 17, "对白", AudiobookSegmentKind.DIALOGUE, 0.35f)
        )
        val fromRules = DialogueCompanionPolicy.buildChapterDialogueUnits(0, body, emptyList(), emptyList(), fallbackRules)
        assertEquals(2, fromRules.size)
        assertEquals("苏清", fromRules[0].speaker)
        assertNull(fromRules[1].speaker)
    }

    @Test
    fun `scroll line fraction clamps invalid and out of range values`() {
        assertEquals(
            DialogueCompanionSettings.DEFAULT_SCROLL_LINE_FRACTION,
            DialogueCompanionSettings.normalizeScrollLineFraction(Float.NaN),
            0.0001f
        )
        assertEquals(
            DialogueCompanionSettings.MIN_SCROLL_LINE_FRACTION,
            DialogueCompanionSettings.normalizeScrollLineFraction(0.02f),
            0.0001f
        )
        assertEquals(
            DialogueCompanionSettings.MAX_SCROLL_LINE_FRACTION,
            DialogueCompanionSettings.normalizeScrollLineFraction(0.98f),
            0.0001f
        )
    }

    @Test
    fun `cross chapter scroll orders earlier chapter first and skips replaying completed paged continuation`() {
        val policy = DialogueCompanionPolicy()
        policy.onSettingsChanged(DialogueCompanionMode.AUTO_FOLLOW, PageMode.SCROLL, 0.45f)

        val ch1End = unit("c1", 4200, 4210, "「第一章末尾。」", chapter = 1)
        val ch2Start = unit("c2", 12, 22, "「第二章开头。」", chapter = 2)
        val crossAction = policy.onScrollEvaluated(
            visible = listOf(
                CompanionVisibleDialogue(ch2Start, 350f, 390f),
                CompanionVisibleDialogue(ch1End, 200f, 240f)
            ),
            readingLineY = 450f,
            atBottom = false
        )
        assertTrue(crossAction is DialogueCompanionAction.PlayQueueNow)
        assertEquals(
            listOf("ch1:4200-4210", "ch2:12-22"),
            (crossAction as DialogueCompanionAction.PlayQueueNow).queue.map { it.id }
        )

        // Paged cross-page continuation should not replay the already-finished unit on the next page.
        val paged = DialogueCompanionPolicy(pageDebounceMs = 320L)
        paged.onSettingsChanged(DialogueCompanionMode.AUTO_FOLLOW, PageMode.PAGINATED)
        val longLine = unit("long", 100, 180, "「跨页的长对白。」", chapter = 0)
        val nextLine = unit("next", 200, 220, "「下一页新对白。」", chapter = 0)
        val p1 = paged.onPageEntered("0:0:0", listOf(longLine)) as DialogueCompanionAction.SchedulePageAutoPlay
        paged.onUnitStarted("ch0:100-180", p1.generation, isSynthesizing = false)
        assertNull(paged.onUnitFinished("ch0:100-180", p1.generation))

        val p2 = paged.onPageEntered("0:1:140", listOf(longLine, nextLine)) as DialogueCompanionAction.SchedulePageAutoPlay
        assertEquals(listOf("ch0:200-220"), p2.queue.map { it.id })
    }

    @Test
    fun `controller enforces active gate circuit breaker and tap stop callback`() = runTest {
        var failAll = true
        val failingSpeaker = object : DialogueCompanionSpeaker {
            val attempts = mutableListOf<String>()
            override suspend fun playUnit(
                bookId: Long,
                unit: CompanionDialogueUnit,
                shouldContinue: () -> Boolean,
                onPlaying: () -> Unit
            ): Boolean {
                attempts += unit.id
                return !failAll
            }
            override fun stopImmediate() = Unit
        }
        var stoppedOtherSpeech = 0
        val controller = DialogueCompanionController(
            scope = this,
            speaker = failingSpeaker,
            policy = DialogueCompanionPolicy(pageDebounceMs = 100L),
            onBeforeTapPlay = { stoppedOtherSpeech += 1 }
        )
        controller.bindBook(1L)
        controller.updateSettings(DialogueCompanionMode.AUTO_FOLLOW, PageMode.PAGINATED, 0.45f)

        // Inactive gate blocks scheduling completely.
        controller.setActive(false)
        controller.onPageEntered("0:0:0", listOf(unit("a", 0, 5, "「一」")))
        advanceTimeBy(200L)
        runCurrent()
        assertTrue(failingSpeaker.attempts.isEmpty())

        // Re-enable active gate: 3-item queue trips circuit breaker after 2 consecutive failures.
        controller.setActive(true)
        controller.onPageEntered(
            "0:1:10",
            listOf(unit("a", 10, 15, "「一」"), unit("b", 20, 25, "「二」"), unit("c", 30, 35, "「三」"))
        )
        advanceTimeBy(150L)
        runCurrent()
        assertEquals(2, failingSpeaker.attempts.size)

        // Tap invokes onBeforeTapPlay callback to silence overlapping tap-to-speak audio.
        failAll = false
        controller.onUnitTapped(unit("tap", 40, 46, "「点读」"), listOf(unit("tap", 40, 46, "「点读」")))
        runCurrent()
        assertEquals(1, stoppedOtherSpeech)
    }

    @Test
    fun `explicit narrator segment is never reclaimed by rule fallback and rangeMapper remaps offsets`() {
        val body = "标题「引用」与一「对话」"
        val roles = listOf(
            AudiobookRoleEntity(id = 1L, bookId = 1L, name = "旁白", kind = AudiobookRoleKind.NARRATOR.name),
            AudiobookRoleEntity(id = 2L, bookId = 1L, name = "林晚", kind = AudiobookRoleKind.CHARACTER.name)
        )
        val segments = listOf(
            AudiobookSegmentEntity(id = 1L, bookId = 1L, chapterIndex = 0, startCharOffset = 2, endCharOffset = 6, roleId = 1L),
            AudiobookSegmentEntity(id = 2L, bookId = 1L, chapterIndex = 0, startCharOffset = 7, endCharOffset = 11, roleId = 2L)
        )
        val ruleFallback = listOf(
            DraftAudiobookSegment(2, 6, "对白", AudiobookSegmentKind.DIALOGUE, 0.9f),
            DraftAudiobookSegment(7, 11, "林晚", AudiobookSegmentKind.DIALOGUE, 0.9f)
        )
        val units = DialogueCompanionPolicy.buildChapterDialogueUnits(
            chapterIndex = 0,
            body = body,
            segments = segments,
            roles = roles,
            ruleSegments = ruleFallback,
            rangeMapper = { s, e -> if (s == 7 && e == 11) 8 until 12 else s until e }
        )
        assertEquals(1, units.size)
        assertEquals("林晚", units.single().speaker)
        assertEquals(8, units.single().startOffset)
        assertEquals(12, units.single().endOffset)
    }
}
