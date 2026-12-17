package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.illustrationv2.storyboardSplitSystemPrompt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneBeatCoalescerTest {
    private fun fragmentsOf(body: String): List<IntRange> = buildList {
        var start = 0
        while (start < body.length) {
            while (start < body.length && body[start].isWhitespace()) start++
            if (start >= body.length) break
            var end = start
            while (end < body.length && body[end] != '\n' && body[end] != '\r') end++
            var trimmedEnd = end
            while (trimmedEnd > start && body[trimmedEnd - 1].isWhitespace()) trimmedEnd--
            add(start until trimmedEnd)
            start = end + 1
        }
    }

    private fun passagesOf(body: String, texts: List<String>): List<SelectedPassage> {
        var cursor = 0
        return texts.mapIndexed { index, text ->
            val start = body.indexOf(text, cursor)
            val end = start + text.length
            cursor = end
            SelectedPassage("p${index + 1}", 0, start, end, body.substring(start, end), "anchor-${index + 1}")
        }
    }

    @Test fun adjacentSameSceneFragmentsCoalesceIntoOneCompleteBeat() {
        val paragraphs = listOf(
            "雨点敲打着窗棂，林晚推开酒馆的木门。",
            "她抖落肩头的雨珠，目光扫过昏暗的大厅。",
            "柜台后的老板抬起头，把一盏热茶推到她面前。",
            "远处钟楼敲响午夜，林晚握紧了袖中的短刃。",
            "陌生人推门而入，带进一阵潮湿的冷风。"
        )
        val body = paragraphs.joinToString("\n\n")
        val fragments = fragmentsOf(body)
        val merged = coalesceAdjacentBeats(body, listOf(1, 2, 3), fragments)

        assertEquals(1, merged.size)
        assertEquals(fragments[1].first, merged.single().first)
        assertEquals(fragments[3].last, merged.single().last)
        assertEquals(
            paragraphs.subList(1, 4).joinToString("\n\n"),
            body.substring(merged.single().first, merged.single().last + 1)
        )
        assertEquals(merged, SceneBeatCoalescer.coalesceAdjacentBeats(body, listOf(1, 2, 3), fragments))
    }

    @Test fun contiguousFragmentSlicesCoalesceByDefaultWhenNoGapSeparatorExists() {
        val body = "雨夜追逐的场景描写紧接着发生。"
        val fragments = listOf(0..5, 6..12, 13 until body.length)
        val merged = coalesceAdjacentBeats(body, listOf(0, 1, 2), fragments)

        assertEquals(listOf(0 until body.length), merged)
        assertEquals(fragments, coalesceAdjacentBeats(body, listOf(0, 1, 2), fragments, requireParagraphGap = true))
    }

    @Test fun singleNewlineSeparatedSameSceneFragmentsAlsoCoalesce() {
        val body = "雨停了。\n她收起伞。\n远处亮起灯光。"
        val fragments = fragmentsOf(body)
        val merged = coalesceAdjacentBeats(body, listOf(0, 1, 2), fragments)

        assertEquals(1, merged.size)
        assertEquals(fragments.first().first, merged.single().first)
        assertEquals(fragments.last().last, merged.single().last)
    }

    @Test fun explicitSceneSeparatorFragmentStaysIndependent() {
        val body = "她在灯下写信。\n\n***\n\n门外传来脚步声。"
        val fragments = fragmentsOf(body)

        assertEquals(listOf("她在灯下写信。", "***", "门外传来脚步声。"),
            fragments.map { body.substring(it.first, it.last + 1) })
        val merged = coalesceAdjacentBeats(body, listOf(0, 1, 2), fragments)
        assertEquals(fragments, merged)
    }

    @Test fun separatorLineInsideGapPreventsMerging() {
        val paragraphs = listOf("她在灯下写信。", "门外传来脚步声。")
        for (separator in listOf("***", "---", "===")) {
            val body = "${paragraphs[0]}\n\n$separator\n\n${paragraphs[1]}"
            val firstStart = body.indexOf(paragraphs[0])
            val secondStart = body.indexOf(paragraphs[1])
            val fragments = listOf(
                firstStart until firstStart + paragraphs[0].length,
                secondStart until secondStart + paragraphs[1].length
            )
            val merged = coalesceAdjacentBeats(body, listOf(0, 1), fragments)
            assertEquals("separator $separator", fragments, merged)
        }
    }

    @Test fun multipleBlankLinesPreventMerging() {
        val body = "她推开窗。\n\n\n\n雨已经停了。"
        val fragments = fragmentsOf(body)
        val merged = coalesceAdjacentBeats(body, listOf(0, 1), fragments)

        assertEquals(fragments, merged)
    }

    @Test fun timeAndPlaceJumpMarkersPreventMerging() {
        val bodies = listOf(
            "她合上书页。\n\n第二天清晨，马车停在庄园门前。",
            "两人举杯相视。\n\n与此同时，城外的火光冲天而起。",
            "他收起长剑。\n\n另一边，商队正穿过荒漠。",
            "婚礼的钟声回荡。\n\n三日后，她独自回到旧宅。"
        )
        for (body in bodies) {
            val fragments = fragmentsOf(body)
            val merged = coalesceAdjacentBeats(body, listOf(0, 1), fragments)
            assertEquals(body, fragments, merged)
        }
    }

    @Test fun nonAdjacentFragmentsAndOverlongBeatsStaySeparate() {
        val paragraphs = listOf(
            "第1幕的雨声渐起，她望向窗外。",
            "第2幕的灯火摇晃，人群渐渐安静。",
            "第3幕的钟声回荡，她握紧了手心。",
            "第4幕的马车远去，夜色重新合拢。"
        )
        val body = paragraphs.joinToString("\n\n")
        val fragments = fragmentsOf(body)
        assertEquals(
            listOf(fragments[0], fragments[2]),
            coalesceAdjacentBeats(body, listOf(0, 2), fragments)
        )

        val overlongBody = "雨".repeat(500) + "。\n\n" + "风".repeat(500) + "。"
        val overlongFragments = fragmentsOf(overlongBody)
        assertEquals(
            overlongFragments,
            coalesceAdjacentBeats(overlongBody, listOf(0, 1), overlongFragments)
        )
        val shortBody = "甲".repeat(20) + "\n\n" + "乙".repeat(20)
        val shortFragments = fragmentsOf(shortBody)
        assertEquals(
            shortFragments,
            coalesceAdjacentBeats(shortBody, listOf(0, 1), shortFragments, maxMergedChars = 30)
        )
    }

    @Test fun greedyMergeStopsBeforeExceedingMaxMergedChars() {
        val paragraphs = listOf("甲".repeat(20), "乙".repeat(20), "丙".repeat(20))
        val body = paragraphs.joinToString("\n\n")
        val fragments = fragmentsOf(body)
        val merged = coalesceAdjacentBeats(body, listOf(0, 1, 2), fragments, maxMergedChars = 50)

        assertEquals(2, merged.size)
        assertEquals(fragments[0].first, merged[0].first)
        assertEquals(fragments[1].last, merged[0].last)
        assertEquals(fragments[2], merged[1])
    }

    @Test fun selectedPassagesCoalesceAndKeepIdentitySemantics() {
        val paragraphs = listOf(
            "雨夜里的酒馆灯火昏黄。",
            "她推门而入，带进一阵冷风。",
            "老板递来一条干毛巾。"
        )
        val body = paragraphs.joinToString("\n\n") + "\n\n第二天清晨，雨已经停了。"
        val passages = passagesOf(body, paragraphs + "第二天清晨，雨已经停了。")

        val merged = coalesceSelectedPassages(body, passages.take(3))
        assertEquals(1, merged.size)
        val beat = merged.single()
        assertEquals("p1", beat.id)
        assertEquals(0, beat.chapterIndex)
        assertEquals(passages.first().startOffset, beat.startOffset)
        assertEquals(passages[2].endOffset, beat.endOffset)
        assertEquals(body.substring(beat.startOffset, beat.endOffset), beat.text)
        assertTrue(beat.stableAnchor.isEmpty())

        assertEquals(merged, SceneBeatCoalescer.coalesceSelectedPassages(body, passages.take(3)))

        val discrete = coalesceSelectedPassages(body, listOf(passages[0], passages[2]))
        assertEquals(listOf(passages[0], passages[2]), discrete)

        val acrossJump = coalesceSelectedPassages(body, listOf(passages[2], passages[3]))
        assertEquals(listOf(passages[2], passages[3]), acrossJump)
    }

    @Test fun storyboardSplitPromptDefaultsContinuousSelectionToOneShot() {
        val prompt = storyboardSplitSystemPrompt()
        assertTrue(prompt.contains("Scene Beat"))
        assertTrue(prompt.contains("one selected passage defaults to one shot"))
        assertTrue(prompt.contains("never split it into multiple shots just to increase the shot count"))
    }
}