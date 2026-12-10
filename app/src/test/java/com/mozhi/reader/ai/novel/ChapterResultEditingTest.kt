package com.mozhi.reader.ai.novel

import com.mozhi.reader.core.novel.*
import org.junit.Assert.*
import org.junit.Test

class ChapterResultEditingTest {
    private val original = NovelMarkResult(mapOf(1 to listOf(NovelQuoteMark("Hero", ""))),
        listOf(NovelPlaceMark(1, "Room", "Day")),
        listOf(NovelCastMark("Hero", "", "boy", "hair", "robe", "friend", "voice", "id")),
        NovelCgMark(1, "A meeting"))

    @Test fun allowsContentEditsAndRoundTripsThroughStoredCodec() {
        val edit = original.copy(lines = mapOf(1 to listOf(NovelQuoteMark("Friend", NOVEL_FACES.first()))),
            places = listOf(NovelPlaceMark(1, "Garden", "Night")),
            cast = listOf(original.cast.single().copy(looks = "white hair", outfit = "coat")),
            cg = original.cg!!.copy(description = "Under the moon"))
        assertTrue(validChapterResultEdit(original, edit))
        assertEquals(edit, NovelMarksCodec.decode(NovelMarksCodec.encode(edit)))
    }
    @Test fun rejectsSourceCoordinateChangesIdentityChangesAndInvalidLabels() {
        assertFalse(validChapterResultEdit(null, original))
        assertFalse(validChapterResultEdit(original, original.copy(lines = mapOf(2 to original.lines.getValue(1)))))
        assertFalse(validChapterResultEdit(original, original.copy(lines = mapOf(1 to emptyList()))))
        assertFalse(validChapterResultEdit(original, original.copy(places = listOf(NovelPlaceMark(2, "Room", "Day")))))
        assertFalse(validChapterResultEdit(original, original.copy(cg = NovelCgMark(2, "A meeting"))))
        assertFalse(validChapterResultEdit(original, original.copy(cast = listOf(original.cast.single().copy(name = "Other")))))
        assertFalse(validChapterResultEdit(original, original.copy(cast = listOf(original.cast.single().copy(voice = "Other")))))
        assertFalse(validChapterResultEdit(original, original.copy(lines = mapOf(1 to listOf(NovelQuoteMark("Hero", "invalid"))))))
        assertFalse(validChapterResultEdit(original, original.copy(places = listOf(NovelPlaceMark(1, "Room\nHall", "Day")))))
        assertFalse(validChapterResultEdit(original, original.copy(cast = listOf(original.cast.single().copy(looks = "x".repeat(601))))))
    }
}
