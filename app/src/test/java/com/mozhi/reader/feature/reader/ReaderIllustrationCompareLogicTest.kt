package com.mozhi.reader.feature.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderIllustrationCompareLogicTest {
    private fun makePlan(versionIds: List<String>) = ReaderIllustrationViewerPlan(
        paths = versionIds.map { "/img-$it.png" },
        initialIndex = 0,
        slots = versionIds.mapIndexed { idx, id ->
            ReaderIllustrationViewerSlot("g1", id, idx, versionIds.size)
        }
    )

    @Test fun singleVersionNeverEntersCompareMode() {
        val plan = makePlan(listOf("v1"))
        val versions = ReaderIllustrationCompareLogic.extractVersionsForSlot(plan, plan.slots.first(), "v1")
        assertTrue(versions.isEmpty())
        assertNull(ReaderIllustrationCompareLogic.initialState(versions))
    }

    @Test fun twoVersionsDefaultCurrentLeftAndNewestRightAndSwapWorks() {
        val plan = makePlan(listOf("v1", "v2"))
        val versions = ReaderIllustrationCompareLogic.extractVersionsForSlot(plan, plan.slots.first(), adoptedVersionId = "v1")
        val state = ReaderIllustrationCompareLogic.initialState(versions)
        assertNotNull(state)
        assertEquals("v1", state!!.left.versionId)
        assertEquals("v2", state.right.versionId)
        assertFalse(state.rightIsAlreadyCurrent)
        assertFalse(state.hasThreeOrMore)

        val swapped = ReaderIllustrationCompareLogic.swapSides(state)
        assertEquals("v2", swapped.left.versionId)
        assertEquals("v1", swapped.right.versionId)
        assertTrue(swapped.rightIsAlreadyCurrent)
    }

    @Test fun threeOrMoreVersionsSupportPickingSidesWithoutDuplicatingSameImage() {
        val plan = makePlan(listOf("v1", "v2", "v3"))
        val versions = ReaderIllustrationCompareLogic.extractVersionsForSlot(plan, plan.slots.first(), adoptedVersionId = "v3")
        val state = ReaderIllustrationCompareLogic.initialState(versions)!!
        assertTrue(state.hasThreeOrMore)
        assertEquals("v2", state.left.versionId)
        assertEquals("v3", state.right.versionId)
        assertTrue(state.rightIsAlreadyCurrent)

        // Picking right's current index for left swaps them cleanly.
        val pickedSame = ReaderIllustrationCompareLogic.selectLeft(state, 2)
        assertEquals("v3", pickedSame.left.versionId)
        assertEquals("v2", pickedSame.right.versionId)
        assertFalse(pickedSame.rightIsAlreadyCurrent)

        val pickedV1 = ReaderIllustrationCompareLogic.selectRight(pickedSame, 0)
        assertEquals("v3", pickedV1.left.versionId)
        assertEquals("v1", pickedV1.right.versionId)
    }

    @Test fun deletingVersionExitsWhenOnlyOneRemainsAndFindsReplacementForCurrent() {
        val plan = makePlan(listOf("v1", "v2", "v3"))
        val versions = ReaderIllustrationCompareLogic.extractVersionsForSlot(plan, plan.slots.first(), adoptedVersionId = "v3")
        val state = ReaderIllustrationCompareLogic.initialState(versions)!!

        val replacement = ReaderIllustrationCompareLogic.replacementBeforeDeletingCurrent(state, state.right)
        assertNotNull(replacement)
        assertEquals("v1", replacement!!.versionId)

        val afterFirstDelete = ReaderIllustrationCompareLogic.afterDelete(state, "v3")
        assertNotNull(afterFirstDelete)
        assertEquals(2, afterFirstDelete!!.versions.size)
        assertEquals(1, afterFirstDelete.versions.first().versionNumber)
        assertEquals(2, afterFirstDelete.versions.last().versionNumber)

        val afterSecondDelete = ReaderIllustrationCompareLogic.afterDelete(afterFirstDelete, "v2")
        assertNull(afterSecondDelete)
    }

    @Test fun clampSplitStaysWithinSafeVisualBounds() {
        assertEquals(ReaderIllustrationCompareLogic.MIN_SPLIT, ReaderIllustrationCompareLogic.clampSplit(-0.5f), 0.001f)
        assertEquals(ReaderIllustrationCompareLogic.MAX_SPLIT, ReaderIllustrationCompareLogic.clampSplit(1.5f), 0.001f)
        assertEquals(0.42f, ReaderIllustrationCompareLogic.clampSplit(0.42f), 0.001f)
    }
}
