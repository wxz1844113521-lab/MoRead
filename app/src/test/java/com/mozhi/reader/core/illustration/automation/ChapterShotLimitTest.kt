package com.mozhi.reader.core.illustration.automation

import com.mozhi.reader.ai.stpreset.StPresetDirector
import com.mozhi.reader.ai.stpreset.StPresetDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterShotLimitTest {
    private val defaultPolicy = IllustrationAutomationPolicy()

    @Test fun autoLimitScalesByChapterLengthAndFixedClamps() {
        assertEquals(2, resolveChapterShotLimit(0, 1_000, defaultPolicy))
        assertEquals(3, resolveChapterShotLimit(0, 4_000, defaultPolicy))
        assertEquals(5, resolveChapterShotLimit(0, 12_000, defaultPolicy))
        assertEquals(4, resolveChapterShotLimit(4, 12_000, defaultPolicy))
        assertEquals(20, resolveChapterShotLimit(99, 12_000, defaultPolicy))
        assertNull(resolveChapterShotLimit(-1, 12_000, defaultPolicy))
    }

    @Test fun withShotLimitAddsSoftGuidanceOnlyWhenBounded() {
        assertEquals("保持氛围", StPresetDirector.withShotLimit("保持氛围", null))
        val bounded = StPresetDirector.withShotLimit("保持氛围", 4)
        assertTrue(bounded.contains("保持氛围"))
        assertTrue(bounded.contains("4"))
        assertTrue(bounded.contains("从前到后"))
    }

    @Test fun stParseOutcomeHardTruncatesElevenShotsToConfiguredFour() {
        val sentences = (0 until 11).map { "第${it + 1}段场景在灯火通明的长街上铺展开来。" }
        val body = sentences.joinToString("\n")
        val raw = buildString {
            append("<images>")
            sentences.forEachIndexed { index, sentence ->
                append("<image><regex>$sentence</regex><title_styled>镜${index + 1}</title_styled>")
                append("<prompts><scene_composition>scene $index, warm light</scene_composition></prompts></image>")
            }
            append("</images>")
        }
        val outcome = StPresetDirector.parseOutcome(
            document = StPresetDocument(id = "st-1", name = "ST"),
            raw = raw,
            body = body,
            chapterIndex = 0,
            readableEnd = body.length,
            flexibleAnchors = true,
            maxImages = 4
        )
        assertEquals(4, outcome.snapshot.images.size)
        assertEquals(4, outcome.passages.size)
        assertEquals(listOf("镜1", "镜2", "镜3", "镜4"), outcome.snapshot.images.map { it.titleStyled })
        assertTrue(outcome.passages.zipWithNext().all { (a, b) -> a.startOffset < b.startOffset })
        assertTrue(outcome.warnings.any { it.contains("11") && it.contains("4") })
    }
}
