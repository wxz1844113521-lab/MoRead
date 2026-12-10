package com.mozhi.reader.core.novel

import org.junit.Assert.*
import org.junit.Test

class NovelVnActorsTest {
    private fun beat(index: Int, who: String? = null, place: String = "room", image: String? = who?.let { "$it.png" }) =
        NovelVnBeat(index, index + 1, index * 10, index * 10 + 8, "text $index", speaker = who,
            place = place, spritePath = image, isSpeakerActive = who != null && image != null)

    @Test fun identitySurvivesExpressionChangesAndJumpingBackRestoresSnapshot() {
        val source = listOf(beat(0, "a"), beat(1, "b"), beat(2, "a", image = "a-smile.png"), beat(3))
        val compiled = attachVnActors(source)
        assertEquals(listOf("a", "b"), compiled[2].actors.map { it.name })
        assertEquals(0, compiled[2].actors.first().slot)
        assertEquals("a-smile.png", compiled[2].actors.first().spritePath)
        assertTrue(compiled[2].actors.first().active)
        assertFalse(compiled[2].actors.last().active)
        assertTrue(compiled[3].actors.none { it.active })
        assertEquals("a.png", compiled[0].actors.single().spritePath)
        assertEquals(compiled, attachVnActors(source))
        assertEquals(source.map { it.text to it.charStart }, compiled.map { it.text to it.charStart })
    }

    @Test fun sceneChangesAndLongNarrationClearTheCastButUnpicturedSpeakerKeepsItDimmed() {
        val compiled = attachVnActors(listOf(beat(0, "a"), beat(1, "unknown", image = null),
            beat(2), beat(3), beat(4), beat(5), beat(6, "b"), beat(7, place = "garden")))
        assertEquals("a", compiled[1].actors.single().name)
        assertFalse(compiled[1].actors.single().active)
        assertEquals(1, compiled[4].actors.size)
        assertTrue(compiled[5].actors.isEmpty())
        assertTrue(compiled[7].actors.isEmpty())
    }

    @Test fun narrowStageAlwaysKeepsCurrentSpeakerAndOldestActorIsEvicted() {
        val compiled = attachVnActors(listOf(beat(0, "a"), beat(1, "b"), beat(2, "c"), beat(3, "a"), beat(4, "d")))
        val visible = visibleVnActors(compiled[3].actors, 2)
        assertEquals(setOf("a", "c"), visible.map { it.name }.toSet())
        assertTrue(visible.first { it.name == "a" }.active)
        assertEquals(setOf("a", "c", "d"), compiled[4].actors.map { it.name }.toSet())
        assertEquals(listOf(0, 1, 2), compiled[4].actors.map { it.slot })
    }
}
