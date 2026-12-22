package com.mozhi.reader.feature.reader

import com.mozhi.reader.ai.illustrationv2.FrozenPrompt
import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.illustrationv2.SessionStatus
import com.mozhi.reader.ai.illustrationv2.ShotStatus
import com.mozhi.reader.ai.illustrationv2.ShotVersion
import com.mozhi.reader.ai.illustrationv2.sessionInput
import com.mozhi.reader.feature.reader.engine.ArtPlaceholderState
import com.mozhi.reader.feature.reader.engine.ChapterStrip
import com.mozhi.reader.feature.reader.engine.LineMetrics
import com.mozhi.reader.feature.reader.engine.ReaderPageImage
import com.mozhi.reader.feature.reader.engine.TextChapter
import com.mozhi.reader.feature.reader.engine.TextLine
import com.mozhi.reader.feature.reader.engine.TextMeasure
import com.mozhi.reader.feature.reader.engine.TextPage
import com.mozhi.reader.feature.reader.engine.TypesetSpec
import com.mozhi.reader.feature.reader.engine.buildChapterArtPlaceholders
import com.mozhi.reader.feature.reader.engine.embeddedArtLines
import com.mozhi.reader.feature.reader.engine.toArtPlaceholderState
import com.mozhi.reader.feature.reader.render.AsyncImageCacheCore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Wave3ReaderExperienceTest {

    // ---- E8-1: 半章预画状态机 ----

    @Test fun midChapterTrackerQueuesOnEnterAndPreGeneratesOncePastThreshold() {
        val tracker = IllustrationAutomationMidChapterTracker()
        assertTrue(tracker.shouldQueueOnEnter(2))
        assertFalse(tracker.shouldPreGenerateNext(2, 0.2f))
        tracker.markQueued(2, preferNextChapter = false)

        assertFalse(tracker.shouldQueueOnEnter(2))
        assertFalse(tracker.shouldPreGenerateNext(2, 0.44f))
        assertTrue(tracker.shouldPreGenerateNext(2, 0.45f))

        tracker.markQueued(2, preferNextChapter = true)
        assertFalse(tracker.shouldPreGenerateNext(2, 0.8f))

        assertTrue(tracker.shouldQueueOnEnter(3))
        tracker.markQueued(3, preferNextChapter = false)
        assertTrue(tracker.shouldPreGenerateNext(3, 0.5f))
    }

    @Test fun midChapterTrackerMarksPreGeneratedOnDirectMidChapterEntryAndResetsOnError() {
        val tracker = IllustrationAutomationMidChapterTracker()
        assertTrue(tracker.shouldQueueOnEnter(4))
        tracker.markQueued(4, preferNextChapter = true)
        assertFalse(tracker.shouldPreGenerateNext(4, 0.6f))

        tracker.resetChapter(4)
        assertTrue(tracker.shouldQueueOnEnter(4))
        assertTrue(tracker.shouldPreGenerateNext(4, 0.6f))
    }

    // ---- E8-2: 滚动模式新图落位防跳动 ----

    @Test fun scrollReanchorPreservesReadingLineAndIntraLineOffsetWhenImageInsertedAbove() {
        val spec = testTypesetSpec()
        val oldChapter = TextChapter(
            chapterIndex = 1,
            title = "Ch1",
            pages = listOf(
                TextPage(
                    index = 0,
                    chapterPosition = 0,
                    charLength = 30,
                    height = 120f,
                    lines = listOf(
                        textLine(0, 10, top = 0f, bottom = 40f),
                        textLine(10, 10, top = 40f, bottom = 80f),
                        textLine(20, 10, top = 80f, bottom = 120f)
                    )
                )
            ),
            bodyLength = 30
        )
        val newChapter = TextChapter(
            chapterIndex = 1,
            title = "Ch1",
            pages = listOf(
                TextPage(
                    index = 0,
                    chapterPosition = 0,
                    charLength = 30,
                    height = 420f,
                    lines = listOf(
                        textLine(0, 10, top = 0f, bottom = 40f),
                        textLine(10, 0, top = 40f, bottom = 340f), // 新插图落位增高 300px
                        textLine(10, 10, top = 340f, bottom = 380f),
                        textLine(20, 10, top = 380f, bottom = 420f)
                    )
                )
            ),
            bodyLength = 30
        )
        val oldStrip = ChapterStrip(oldChapter, spec)
        val newStrip = ChapterStrip(newChapter, spec)

        val anchor = captureScrollTopAnchor(chapterIndex = 1, strip = oldStrip, anchorY = 92f)
        assertEquals(20, anchor.charOffset)
        assertEquals(12f, anchor.linePixelOffset, 0.01f)
        val adjusted = reanchorAnchorY(anchor, newStrip, maxAnchor = newStrip.totalHeight)
        assertTrue(shouldPreserveScrollAnchor(oldStrip.totalHeight, newStrip.totalHeight, 92f, adjusted))
        assertEquals(392f, adjusted, 0.01f)
        assertFalse(shouldPreserveScrollAnchor(100f, 100.2f, 92f, 92.1f))
    }

    // ---- E8-3: 正文段落级内联占位 ----

    @Test fun placeholderMappingFiltersAdoptedAndHandlesMutualExclusion() {
        assertEquals(ArtPlaceholderState.PLANNING, ShotStatus.UNANALYZED.toArtPlaceholderState())
        assertEquals(ArtPlaceholderState.PLANNING, ShotStatus.REVIEW.toArtPlaceholderState())
        assertEquals(ArtPlaceholderState.PLANNING, ShotStatus.APPROVED.toArtPlaceholderState())
        assertEquals(ArtPlaceholderState.GENERATING, ShotStatus.QUEUED.toArtPlaceholderState())
        assertEquals(ArtPlaceholderState.GENERATING, ShotStatus.REQUESTING.toArtPlaceholderState())
        assertEquals(ArtPlaceholderState.UNKNOWN, ShotStatus.UNKNOWN.toArtPlaceholderState())
        assertEquals(ArtPlaceholderState.FAILED, ShotStatus.FAILED.toArtPlaceholderState())
        assertNull(ShotStatus.ADOPTED.toArtPlaceholderState())
        assertNull(ShotStatus.CANDIDATE.toArtPlaceholderState())

        val baseInput = sessionInput()
        val input = baseInput.copy(
            bookId = 7L,
            chapterIndex = 3,
            passages = listOf(
                SelectedPassage("p1", 3, 10, 30, "雪夜归来", "a1"),
                SelectedPassage("p2", 3, 120, 150, "灯火阑珊", "a2"),
                SelectedPassage("p3", 3, 240, 270, "剑鸣长空", "a3")
            )
        )
        val frozen = FrozenPrompt(
            recipe = baseInput.recipe,
            positive = "snow night",
            negative = "text",
            character = emptyList(),
            loreFingerprint = "lore-v1",
            configFingerprint = "config-v1",
            bodyHash = "body-v1",
            fingerprint = "fp-v1",
            approvedInputFingerprint = "fp"
        )
        val session = GenerationSession(
            id = "s1",
            input = input,
            status = SessionStatus.RUNNING,
            updatedAt = 1000L,
            shots = listOf(
                PlannedShot("sh1", 0, listOf("p1"), "雪夜", status = ShotStatus.REQUESTING),
                PlannedShot("sh2", 1, listOf("p2"), "灯火", status = ShotStatus.FAILED),
                PlannedShot(
                    "sh3", 2, listOf("p3"), "剑鸣",
                    status = ShotStatus.ADOPTED,
                    adoptedVersionId = "v1",
                    versions = listOf(ShotVersion(id = "v1", frozenPrompt = frozen, status = ShotStatus.ADOPTED, createdAt = 1000L))
                )
            )
        )

        val placeholders = listOf(session).buildChapterArtPlaceholders(
            bookId = 7L,
            chapterIndex = 3,
            adoptedOffsets = setOf(10) // p1 已有正式图采用 -> 互斥隐藏占位
        )
        assertEquals(1, placeholders.size)
        assertEquals(120, placeholders[0].anchor)
        assertEquals(ArtPlaceholderState.FAILED.wireKey, placeholders[0].placeholderKind)

        var retriedChapter = -1
        var openedQueue: Pair<Long, Int>? = null
        val handledFailed = handleArtPlaceholderTap(
            ReaderPageImage("", 3, 50, placeholderKind = ArtPlaceholderState.FAILED.wireKey),
            bookId = 7L,
            onRetryChapter = { retriedChapter = it },
            onOpenQueue = { b, c -> openedQueue = b to c }
        )
        assertTrue(handledFailed)
        assertEquals(3, retriedChapter)
        assertNull(openedQueue)

        val handledGenerating = handleArtPlaceholderTap(
            ReaderPageImage("", 3, 10, placeholderKind = ArtPlaceholderState.GENERATING.wireKey),
            bookId = 7L,
            onRetryChapter = { retriedChapter = it },
            onOpenQueue = { b, c -> openedQueue = b to c }
        )
        assertTrue(handledGenerating)
        assertEquals(7L to 3, openedQueue)

        val lines = embeddedArtLines(placeholders[0], 0f, 600f, testTypesetSpec(), fakeTextMeasure(), 80)
        assertEquals(1, lines.size)
        assertNotNull(lines[0].inlineImage?.placeholderKind)
        assertTrue(lines[0].inlineImage!!.height in 112f..180f)
    }

    // ---- E8-4: 异步图片预解码缓存 ----

    @Test fun asyncImageCacheReturnsNullOnMissDeduplicatesAndRecyclesOnRelease() {
        data class FakeBitmap(val size: Int, var recycled: Boolean = false)

        val pendingDecode = mutableListOf<() -> Unit>()
        val mainQueue = mutableListOf<() -> Unit>()
        var decodedCallbacks = 0
        var cancelledCount = 0

        val cache = AsyncImageCacheCore<FakeBitmap>(
            maxSize = 10,
            sizeOf = { it.size },
            isRecycled = { it.recycled },
            recycle = { it.recycled = true },
            postMain = { mainQueue += it },
            launchDecode = { work ->
                pendingDecode += work
                Any()
            },
            cancelDecode = { cancelledCount++ },
            onDecoded = { decodedCallbacks++ }
        )

        var decodeInvocations = 0
        assertNull(cache.getOrSchedule("img1") { decodeInvocations++; FakeBitmap(6) })
        assertNull(cache.getOrSchedule("img1") { decodeInvocations++; FakeBitmap(6) })
        assertEquals(1, pendingDecode.size) // 并发 miss 去重

        pendingDecode.removeAt(0).invoke()
        assertEquals(1, decodeInvocations)
        mainQueue.removeAt(0).invoke()
        assertEquals(1, decodedCallbacks)

        val hit = cache.getOrSchedule("img1") { error("should hit cache") }
        assertNotNull(hit)
        assertFalse(hit!!.recycled)

        // release 后晚到的解码结果必须立即回收且不入缓存
        assertNull(cache.getOrSchedule("img2") { FakeBitmap(6) })
        cache.release()
        assertTrue(hit.recycled)
        assertEquals(1, cancelledCount)
        pendingDecode.removeAt(0).invoke()
        mainQueue.removeAt(0).invoke()
        assertEquals(1, decodedCallbacks)
        assertNull(cache.getOrSchedule("img2") { error("released") })
    }

    // ---- E6-8: 双击正文空白不闪工具栏 ----

    @Test fun blankTapHandlerPreventsToolbarFlashOnDoubleTap() {
        val scheduled = mutableListOf<Pair<Any, () -> Unit>>()
        val cancelled = mutableSetOf<Any>()
        val handler = ReaderBlankTapHandler(
            windowMs = 300L,
            postDelayed = { _, action ->
                val token = Any()
                scheduled += token to action
                token
            },
            cancelPending = { cancelled += it }
        )

        var singleTaps = 0
        var doubleTaps = 0
        handler.onTap(doubleTap = { doubleTaps++ }, onSingleTap = { singleTaps++ })
        assertEquals(0, singleTaps)
        assertEquals(0, doubleTaps)

        handler.onTap(doubleTap = { doubleTaps++ }, onSingleTap = { singleTaps++ })
        assertEquals(1, doubleTaps)
        assertEquals(0, singleTaps)
        assertEquals(1, cancelled.size)

        // 单击超时后触发工具栏
        handler.onTap(doubleTap = { doubleTaps++ }, onSingleTap = { singleTaps++ })
        scheduled.last().second.invoke()
        assertEquals(1, singleTaps)
        assertEquals(1, doubleTaps)

        // 无双击回调时立即触发单击
        handler.onTap(doubleTap = null, onSingleTap = { singleTaps++ })
        assertEquals(2, singleTaps)
    }

    // ---- E5-2 / 真机 P2-1: 伴读悬浮球二次点击 ----

    @Test fun companionOrbExpandsOnFirstTapAndOpensAssistantOnSecondTap() {
        val state = CompanionOrbInteractionState()
        assertFalse(state.expanded)

        assertEquals(CompanionOrbTapResult.EXPAND, state.onTap())
        assertTrue(state.expanded)
        assertEquals(1, state.expandToken)

        assertEquals(CompanionOrbTapResult.OPEN_ASSISTANT, state.onTap())
        assertEquals(CompanionOrbTapResult.OPEN_ASSISTANT, state.onTap())

        state.onDragStart()
        assertTrue(state.dragging)
        state.onDragEnd()
        assertFalse(state.dragging)
        assertFalse(state.expanded)
        assertEquals(CompanionOrbTapResult.EXPAND, state.onTap())
    }

    private fun testTypesetSpec() = TypesetSpec(
        visibleWidth = 600f,
        visibleHeight = 1200f,
        contentLineStep = 48f,
        titleLineStep = 56f,
        paragraphSpacing = 20f,
        blankLineSpacing = 32f,
        titleTopSpacing = 24f,
        titleBottomSpacing = 16f
    )

    private fun textLine(offset: Int, length: Int, top: Float, bottom: Float) = TextLine(
        text = "",
        columns = emptyList(),
        lineTop = top,
        lineBase = bottom - 8f,
        lineBottom = bottom,
        startX = 0f,
        isTitle = false,
        isParagraphEnd = false,
        chapterPosition = offset,
        charLength = length
    )

    private fun fakeTextMeasure() = object : TextMeasure {
        override fun charWidths(text: String, isTitle: Boolean): FloatArray = FloatArray(text.length) { 16f }
        override fun metrics(isTitle: Boolean): LineMetrics = LineMetrics(36f, 6f)
        override fun breakLines(text: String, isTitle: Boolean, availableWidth: Float, firstLineIndent: Float): IntArray = intArrayOf(0)
        override fun indentColumnWidth(): Float = 16f
    }
}
