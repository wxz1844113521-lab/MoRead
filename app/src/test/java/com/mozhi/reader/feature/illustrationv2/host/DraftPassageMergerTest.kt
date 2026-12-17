package com.mozhi.reader.feature.illustrationv2.host

import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftPassageMergerTest {
    private val pA = SelectedPassage("a", 2, 5, 8, "one", "anchor-a")
    private val pB = SelectedPassage("b", 2, 12, 16, "two", "anchor-b")
    private val pC = SelectedPassage("c", 2, 30, 34, "late", "anchor-c")

    @Test fun mergePassagesIntoSingleShotSortsByOffsetJoinsTextAndKeepsEarliestAnchor() {
        val merged = DraftPassageMerger.mergePassagesIntoSingleShot(listOf(pC, pA, pB))

        assertEquals("a", merged.id)
        assertEquals(2, merged.chapterIndex)
        assertEquals(5, merged.startOffset)
        assertEquals(34, merged.endOffset)
        assertEquals("one\ntwo\nlate", merged.text)
        assertEquals("anchor-a", merged.stableAnchor)
    }

    @Test fun mergePassagesIntoSingleShotPassesSinglePassageThrough() {
        val merged = DraftPassageMerger.mergePassagesIntoSingleShot(listOf(pA))

        assertSame(pA, merged)
    }

    @Test fun canMergePassagesRequiresMoreThanOnePassage() {
        assertFalse(DraftPassageMerger.canMergePassages(emptyList()))
        assertFalse(DraftPassageMerger.canMergePassages(listOf(pA)))
        assertTrue(DraftPassageMerger.canMergePassages(listOf(pA, pB)))
    }

    @Test fun acceptIncomingReplacesOldDraftsInsteadOfAccumulating() {
        val old = SelectedPassage("old", 2, 100, 103, "old", "anchor-old")
        val current = DraftMergeState(drafts = listOf(old), unmergedDrafts = listOf(old))

        val next = DraftPassageMerger.acceptIncoming(current, listOf(pC, pA, pB))

        assertEquals(1, next.drafts.size)
        assertEquals("one\ntwo\nlate", next.drafts.single().text)
        assertEquals(5, next.drafts.single().startOffset)
        assertEquals(34, next.drafts.single().endOffset)
        assertTrue(next.drafts.none { it.id == "old" })
        assertEquals(listOf(pC, pA, pB), next.unmergedDrafts)
        assertEquals(listOf(pC, pA, pB), next.rawIncomingPassages)
    }

    @Test fun acceptIncomingSinglePassageDoesNotMergeOrKeepOldUnmergedDrafts() {
        val current = DraftMergeState(drafts = listOf(pA), unmergedDrafts = listOf(pA, pB, pC))

        val next = DraftPassageMerger.acceptIncoming(current, listOf(pB))

        assertEquals(listOf(pB), next.drafts)
        assertTrue(next.unmergedDrafts.isEmpty())
        assertTrue(next.rawIncomingPassages.isEmpty())
    }

    @Test fun acceptIncomingEmptyKeepsCurrentState() {
        val current = DraftMergeState(drafts = listOf(pB), unmergedDrafts = listOf(pB))

        assertEquals(current, DraftPassageMerger.acceptIncoming(current, emptyList()))
    }

    @Test fun mergeAndSplitToggleLosslesslyWithOriginalIncomingSegments() {
        val accepted = DraftPassageMerger.acceptIncoming(DraftMergeState(), listOf(pC, pA, pB))
        val merged = accepted.drafts.single()

        val split = DraftPassageMerger.splitToParagraphs(accepted.drafts, accepted.unmergedDrafts)
        assertEquals(listOf(pC, pA, pB), split.drafts)
        assertEquals(listOf(pC, pA, pB), split.unmergedDrafts)

        val mergedAgain = DraftPassageMerger.mergeToSingle(split.drafts, split.unmergedDrafts)
        assertEquals(listOf(merged), mergedAgain.drafts)
        assertEquals(listOf(pC, pA, pB), mergedAgain.unmergedDrafts)

        val splitAgain = DraftPassageMerger.splitToParagraphs(mergedAgain.drafts, mergedAgain.unmergedDrafts)
        assertEquals(listOf(pC, pA, pB), splitAgain.drafts)
    }

    @Test fun mergeFromMultipleDraftsRemembersExactSegmentsForRestore() {
        val ordered = listOf(pB, pA)

        val merged = DraftPassageMerger.mergeToSingle(ordered, emptyList())

        assertEquals(1, merged.drafts.size)
        assertEquals("one\ntwo", merged.drafts.single().text)
        assertEquals(5, merged.drafts.single().startOffset)
        assertEquals(16, merged.drafts.single().endOffset)
        assertEquals(ordered, merged.unmergedDrafts)

        val restored = DraftPassageMerger.splitToParagraphs(merged.drafts, merged.unmergedDrafts)
        assertEquals(ordered, restored.drafts)
    }

    @Test fun mergeSingleAlreadyMergedDraftIsNoOp() {
        val accepted = DraftPassageMerger.acceptIncoming(DraftMergeState(), listOf(pC, pA, pB))

        val again = DraftPassageMerger.mergeToSingle(accepted.drafts, accepted.unmergedDrafts)

        assertEquals(accepted, again)
    }

    @Test fun splitFallsBackToNewlinesWhenNoUnmergedSegmentsAreRemembered() {
        val merged = SelectedPassage("m", 2, 5, 12, "one\ntwo", "")

        val split = DraftPassageMerger.splitToParagraphs(listOf(merged), emptyList())

        assertEquals(listOf("one", "two"), split.drafts.map { it.text })
        assertEquals(listOf(5, 9), split.drafts.map { it.startOffset })
        assertEquals(listOf(8, 12), split.drafts.map { it.endOffset })
        assertEquals(2, split.drafts.map { it.id }.distinct().size)
        assertTrue(split.drafts.all { it.stableAnchor.isBlank() })
        assertTrue(split.unmergedDrafts.isEmpty())
    }

    @Test fun splitWithoutNewlinesKeepsDraftUnchanged() {
        val single = SelectedPassage("m", 2, 5, 8, "one", "anchor-m")

        val split = DraftPassageMerger.splitToParagraphs(listOf(single), emptyList())

        assertEquals(listOf(single), split.drafts)
        assertTrue(split.unmergedDrafts.isEmpty())
    }

    @Test fun snapshotPassagesExpandsMergedDraftToValidatedOriginalSegments() {
        val accepted = DraftPassageMerger.acceptIncoming(DraftMergeState(), listOf(pC, pA, pB))

        assertEquals(listOf(pC, pA, pB),
            DraftPassageMerger.snapshotPassages(accepted.drafts, accepted.unmergedDrafts))
        assertEquals(listOf(pA, pB),
            DraftPassageMerger.snapshotPassages(listOf(pA, pB), emptyList()))
    }
}