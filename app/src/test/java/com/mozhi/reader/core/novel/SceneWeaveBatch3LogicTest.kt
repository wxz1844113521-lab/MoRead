package com.mozhi.reader.core.novel

import com.mozhi.reader.core.speech.SegmentVoiceTake
import com.mozhi.reader.core.speech.SegmentVoiceTakeStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SceneWeaveBatch3LogicTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun takeStoreCapsHistoryAtFiveAndPersistsAcrossInstances() = runTest {
        val file = tmp.newFile("takes.json")
        val store = SegmentVoiceTakeStore.forFile(file)
        val key = SegmentVoiceTakeStore.scriptKey(1L, 0, 10L)
        repeat(7) { idx ->
            store.recordTake(
                key,
                SegmentVoiceTake(id = "t$idx", audioPath = "/a/$idx.mp3", speakerName = "林晚", roleId = 1L, instruction = "语气$idx")
            )
        }
        val reloaded = SegmentVoiceTakeStore.forFile(file)
        val takes = reloaded.getTakes(key)
        assertEquals(SegmentVoiceTakeStore.MAX_TAKES_PER_LINE, takes.size)
        assertEquals(listOf("t2", "t3", "t4", "t5", "t6"), takes.map { it.id })
        assertEquals(4, reloaded.getSelectedIndex(key))
        reloaded.selectTake(key, 1)
        assertEquals(1, SegmentVoiceTakeStore.forFile(file).getSelectedIndex(key))
    }

    @Test
    fun reuserAppliesChapterIllustrationsWithoutOverwritingDedicatedBackground() {
        val beats = listOf(
            NovelVnBeat(0, 1, 0, 20, "开场雨夜，青石微湿。"),
            NovelVnBeat(1, 2, 20, 45, "林晚撑伞站在檐下。", speaker = "林晚"),
            NovelVnBeat(2, 3, 45, 70, "廊灯映照她的背影。", backgroundPath = "/vn/bg-corridor.png"),
            NovelVnBeat(3, 4, 70, 95, "沈砚推门走了进来。", speaker = "沈砚")
        )
        val anchors = listOf(
            ChapterIllustrationAnchor(1L, "/reader/ch1-1.png", charOffset = 22, sourceText = "林晚撑伞"),
            ChapterIllustrationAnchor(2L, "/reader/ch1-2.png", charOffset = 75, sourceText = "沈砚推门")
        )
        val merged = NovelVnIllustrationReuser.applyToBeats(beats, anchors)
        assertNull(merged[0].backgroundPath)
        assertEquals("/reader/ch1-1.png", merged[1].backgroundPath)
        assertEquals("/reader/ch1-1.png", merged[1].cgPath)
        // Dedicated VN background stays untouched.
        assertEquals("/vn/bg-corridor.png", merged[2].backgroundPath)
        assertEquals("/reader/ch1-2.png", merged[3].backgroundPath)
        assertEquals("/reader/ch1-2.png", merged[3].cgPath)
    }

    @Test
    fun buildActsDeduplicatesAndMapsBeatIndexesCleanly() {
        val beats = listOf(
            NovelVnBeat(0, 1, 0, 30, "细雨落上青石台阶。"),
            NovelVnBeat(1, 2, 30, 60, "林晚回眸望向廊灯。", speaker = "林晚"),
            NovelVnBeat(2, 3, 60, 90, "沈砚立于阴影边缘。", speaker = "沈砚")
        )
        val anchors = listOf(
            ChapterIllustrationAnchor(1L, "/img/1.png", charOffset = 5, sourceText = "细雨落上青石"),
            ChapterIllustrationAnchor(2L, "/img/1.png", charOffset = 35, sourceText = "重复图片应去重"),
            ChapterIllustrationAnchor(3L, "/img/2.png", charOffset = 65, sourceText = "沈砚立于阴影")
        )
        val acts = NovelVnIllustrationReuser.buildActs(beats, anchors)
        assertEquals(2, acts.size)
        assertEquals(1, acts[0].actIndex)
        assertEquals(0, acts[0].anchorBeatIndex)
        assertEquals("细雨落上青石", acts[0].excerpt)
        assertEquals(2, acts[1].actIndex)
        assertEquals(2, acts[1].anchorBeatIndex)
        assertEquals("/img/2.png", acts[1].imagePath)
    }

    @Test
    fun buildActsFallsBackToVnBackgroundsWhenNoReaderIllustrationsExist() {
        val beats = listOf(
            NovelVnBeat(0, 1, 0, 20, "庭院静谧。", backgroundPath = "/vn/yard.png"),
            NovelVnBeat(1, 2, 20, 40, "风吹落叶。", backgroundPath = "/vn/yard.png"),
            NovelVnBeat(2, 3, 40, 60, "书房点灯。", backgroundPath = "/vn/study.png")
        )
        val acts = NovelVnIllustrationReuser.buildActs(beats, emptyList())
        assertEquals(2, acts.size)
        assertEquals(0, acts[0].anchorBeatIndex)
        assertEquals(2, acts[1].anchorBeatIndex)
    }
}
