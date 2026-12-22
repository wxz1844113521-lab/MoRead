package com.mozhi.reader.feature.reader

import com.mozhi.reader.core.database.entity.IllustrationEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderIllustrationViewerTest {
    @Test fun versionsStayAdjacentAndChapterImagesRemainInStoryOrder() {
        val plan = resolveReaderIllustrationViewer(
            ReaderIllustrationViewerState(
                images = listOf(
                    ReaderIllustrationViewerImage("scene-1", listOf(
                        ReaderIllustrationViewerVersion("v1", "/scene-1-v1.png"),
                        ReaderIllustrationViewerVersion("v2", "/scene-1-v2.png")
                    )),
                    ReaderIllustrationViewerImage("scene-2", listOf(
                        ReaderIllustrationViewerVersion("v1", "/scene-2.png")
                    ))
                ),
                initialImageId = "scene-1",
                initialVersionId = "v2"
            )
        )

        assertEquals(listOf("/scene-1-v1.png", "/scene-1-v2.png", "/scene-2.png"), plan.paths)
        assertEquals(1, plan.initialIndex)
    }

    @Test fun missingSelectedVersionFallsBackToItsImageThenFirstAvailableImage() {
        val state = ReaderIllustrationViewerState(
            images = listOf(
                ReaderIllustrationViewerImage("empty", listOf(ReaderIllustrationViewerVersion("v0", ""))),
                ReaderIllustrationViewerImage("scene", listOf(ReaderIllustrationViewerVersion("v1", "/scene.png")))
            ),
            initialImageId = "scene",
            initialVersionId = "missing"
        )

        assertEquals(0, resolveReaderIllustrationViewer(state).initialIndex)
        assertEquals(listOf("/scene.png"), resolveReaderIllustrationViewer(state).paths)
        assertEquals(0, resolveReaderIllustrationViewer(state.copy(initialImageId = "unknown")).initialIndex)
    }

    @Test fun emptyGalleryDoesNotOpenAViewer() {
        val plan = resolveReaderIllustrationViewer(
            ReaderIllustrationViewerState(emptyList(), initialImageId = "missing")
        )

        assertTrue(plan.paths.isEmpty())
        assertEquals(0, plan.initialIndex)
    }

    @Test fun isViewerSlotRedrawingMatchesVersionOrImageId() {
        val slot = ReaderIllustrationViewerSlot(imageId = "10", versionId = "11", versionIndex = 0, versionCount = 2)
        assertFalse(isViewerSlotRedrawing(slot, emptySet()))
        assertFalse(isViewerSlotRedrawing(null, setOf("10")))
        assertFalse(isViewerSlotRedrawing(slot, setOf("99")))
        assertTrue(isViewerSlotRedrawing(slot, setOf("11")))
        assertTrue(isViewerSlotRedrawing(slot, setOf("10")))
    }

    @Test fun resolveViewerTargetArtFindsCurrentOrHistoricalVersionAndPathFallback() = runTest {
        val current = sampleArt(id = 20L, chapter = 2, offset = 40, path = "/ch2-v2.png")
        val old = sampleArt(id = 19L, chapter = 2, offset = 40, path = "/ch2-v1.png")
        val other = sampleArt(id = 30L, chapter = 2, offset = 90, path = "/ch2-other.png")

        val byCurrent = resolveViewerTargetArt(
            visibleIllustrations = listOf(current, other),
            imageId = "20",
            versionId = "20",
            path = "/ch2-v2.png",
            fallbackChapterIndex = 2,
            loadVersions = { listOf(old, current) }
        )
        assertEquals(20L, byCurrent.second?.id)
        assertEquals(20L, byCurrent.first.illustrationId)
        assertEquals(40, byCurrent.first.sourceOffset)

        val byHistory = resolveViewerTargetArt(
            visibleIllustrations = listOf(current, other),
            imageId = "20",
            versionId = "19",
            path = "/ch2-v1.png",
            fallbackChapterIndex = 2,
            loadVersions = { if (it.id == 20L) listOf(old, current) else listOf(it) }
        )
        assertEquals(19L, byHistory.second?.id)
        assertEquals("/ch2-v1.png", byHistory.first.imagePath)

        val byPathOnly = resolveViewerTargetArt(
            visibleIllustrations = listOf(current, other),
            imageId = "999",
            versionId = "998",
            path = "/ch2-v1.png",
            fallbackChapterIndex = 2,
            loadVersions = { if (it.id == 20L) listOf(old, current) else listOf(it) }
        )
        assertEquals(19L, byPathOnly.second?.id)
    }

    @Test fun resolveRefreshedViewerSelectionMovesToNewRedrawnVersionAndKeepsOtherImages() {
        val oldScene1 = ReaderIllustrationViewerImage(
            "10", listOf(ReaderIllustrationViewerVersion("10", "/s1-v1.png"))
        )
        val scene2 = ReaderIllustrationViewerImage(
            "20", listOf(ReaderIllustrationViewerVersion("20", "/s2-v1.png"))
        )
        val newScene1 = ReaderIllustrationViewerImage(
            "11", listOf(
                ReaderIllustrationViewerVersion("10", "/s1-v1.png"),
                ReaderIllustrationViewerVersion("11", "/s1-v2.png")
            )
        )

        // 重画 scene1 完成后：自动指向新版本 11
        val movedToNew = resolveRefreshedViewerSelection(
            newImages = listOf(newScene1, scene2),
            activeImageId = "10",
            activeVersionId = "10",
            previousImages = listOf(oldScene1, scene2)
        )
        assertEquals("11" to "11", movedToNew)

        // 如果用户正在看另一张图 scene2，则稳稳留在 scene2
        val keptOther = resolveRefreshedViewerSelection(
            newImages = listOf(newScene1, scene2),
            activeImageId = "20",
            activeVersionId = "20",
            previousImages = listOf(oldScene1, scene2)
        )
        assertEquals("20" to "20", keptOther)
    }

    private fun sampleArt(id: Long, chapter: Int, offset: Int, path: String) = IllustrationEntity(
        id = id,
        bookId = 1L,
        chapterIndex = chapter,
        charOffset = offset,
        sourceText = "snippet-$id",
        prompt = "1girl, silver hair",
        imagePath = path,
        createdByPersonaId = null,
        createdAt = id * 100L
    )
}
