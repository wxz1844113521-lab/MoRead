package com.mozhi.reader.core.library

import com.mozhi.reader.ai.media.LookSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CharacterVisualTimelineTest {
    @Test
    fun historicalChapterUsesLatestLookThatHadStartedByThen() {
        val looks = listOf(
            LookSpec("early", "hero", "Hero", sinceChapter = 0, natural = "black hair, white shirt"),
            LookSpec("middle", "hero", "Hero", sinceChapter = 12, natural = "long hair, beige coat"),
            LookSpec("future", "hero", "Hero", sinceChapter = 35, natural = "short hair, dark jacket")
        )

        assertEquals("early", looks.effectiveLookForChapter(8)?.id)
        assertEquals("middle", looks.effectiveLookForChapter(20)?.id)
        assertEquals("future", looks.effectiveLookForChapter(35)?.id)
        assertNull(looks.effectiveLookForChapter(-1))
    }

    @Test
    fun duplicateStartChapterUsesStableIdTieBreak() {
        val looks = listOf(
            LookSpec("z-version", "hero", "Hero", sinceChapter = 5, natural = "red hair"),
            LookSpec("a-version", "hero", "Hero", sinceChapter = 5, natural = "blue hair")
        )

        assertEquals("z-version", looks.effectiveLookForChapter(5)?.id)
    }

    @Test
    fun futureCandidateDoesNotApplyToAnEarlierChapter() {
        val evidence = com.mozhi.reader.ai.media.LookAttribute("hair", "silver", 4, 10, 30, "她的银发垂落")
        val looks = listOf(
            LookSpec("confirmed", "hero", "Hero", sinceChapter = 0, natural = "black hair",
                attributes = listOf(evidence), source = "text"),
            LookSpec("candidate", "hero", "Hero", sinceChapter = 8, natural = "silver hair",
                attributes = listOf(evidence), source = "text")
        )

        val selected = looks.effectiveLookForChapter(7)
        assertEquals("confirmed", selected?.id)
        assertEquals(evidence, selected?.attributes?.single())
        assertEquals(4, selected?.attributes?.single()?.chapterIndex)
        assertEquals("candidate", looks.effectiveLookForChapter(8)?.id)
    }
}
