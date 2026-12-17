package com.mozhi.reader.feature.reader

import org.junit.Assert.assertEquals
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
}
