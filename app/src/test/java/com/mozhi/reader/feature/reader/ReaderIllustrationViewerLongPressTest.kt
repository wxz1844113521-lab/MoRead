package com.mozhi.reader.feature.reader

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.datastore.ReaderTheme
import com.mozhi.reader.feature.reader.engine.ReaderPageImage
import com.mozhi.reader.ui.theme.AppearanceSettings
import com.mozhi.reader.ui.theme.MoReadTheme
import com.mozhi.reader.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class ReaderIllustrationViewerLongPressTest {
    @get:Rule val compose = createComposeRule()

    private fun samplePlan() = ReaderIllustrationViewerPlan(
        paths = listOf("/tmp/viewer-1.png", "/tmp/viewer-2.png"),
        initialIndex = 0,
        slots = listOf(
            ReaderIllustrationViewerSlot("10", "10", 0, 1),
            ReaderIllustrationViewerSlot("20", "20", 0, 1)
        )
    )

    @Test fun longPressTriggersCallbackWithoutTogglingChromeOrPaging() {
        var longPressed: Triple<String, String, String>? = null
        var longPressCount = 0
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.DARK)) {
                ReaderIllustrationViewerContent(
                    plan = samplePlan(),
                    initialChromeVisible = true,
                    onLongPressImage = { imgId, verId, path ->
                        longPressCount++
                        longPressed = Triple(imgId, verId, path)
                    }
                )
            }
        }

        compose.onNodeWithTag("reader-viewer-counter").assertIsDisplayed()
        compose.onNodeWithTag("reader-illustration-viewer").performTouchInput {
            down(center)
            advanceEventTime(750L)
            up()
        }
        compose.mainClock.advanceTimeBy(900L)
        compose.waitForIdle()

        assertEquals(1, longPressCount)
        assertEquals(Triple("10", "10", "/tmp/viewer-1.png"), longPressed)
        // Chrome remains visible (no accidental single tap toggle) and page remains 1 / 2.
        compose.onNodeWithTag("reader-viewer-counter").assertIsDisplayed()
        assertEquals(1, compose.onAllNodesWithTag("reader-viewer-counter").fetchSemanticsNodes().size)
    }

    @Test fun horizontalSwipeSwitchesImageWithoutTriggeringLongPress() {
        var longPressCount = 0
        var lastSlot: Pair<String, String>? = null
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.DARK)) {
                ReaderIllustrationViewerContent(
                    plan = samplePlan(),
                    initialChromeVisible = true,
                    onLongPressImage = { _, _, _ -> longPressCount++ },
                    onCurrentSlotChanged = { imgId, verId -> lastSlot = imgId to verId }
                )
            }
        }

        compose.waitForIdle()
        assertEquals("10" to "10", lastSlot)

        compose.onNodeWithTag("reader-illustration-viewer").performTouchInput {
            swipeLeft(startX = width * 0.8f, endX = width * 0.1f, durationMillis = 150L)
        }
        compose.waitForIdle()

        assertEquals(0, longPressCount)
        assertEquals("20" to "20", lastSlot)
    }

    @Test fun shortTapStillTogglesChromeWhenLongPressEnabled() {
        var longPressCount = 0
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.DARK)) {
                ReaderIllustrationViewerContent(
                    plan = samplePlan(),
                    initialChromeVisible = true,
                    onLongPressImage = { _, _, _ -> longPressCount++ }
                )
            }
        }

        compose.onNodeWithTag("reader-viewer-counter").assertIsDisplayed()
        compose.onNodeWithTag("reader-illustration-viewer").performTouchInput {
            down(center)
            advanceEventTime(60L)
            up()
        }
        compose.mainClock.advanceTimeBy(900L)
        compose.waitForIdle()

        assertEquals(0, longPressCount)
        assertTrue(compose.onAllNodesWithTag("reader-viewer-counter").fetchSemanticsNodes().isEmpty())
    }

    @Test fun redrawingBadgeOnlyShowsForMatchingSlot() {
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.DARK)) {
                ReaderIllustrationViewerContent(
                    plan = samplePlan(),
                    redrawingIds = setOf("10")
                )
            }
        }
        compose.onNodeWithTag("reader-viewer-redraw-badge").assertIsDisplayed()

        compose.onNodeWithTag("reader-illustration-viewer").performTouchInput {
            swipeLeft(startX = width * 0.8f, endX = width * 0.1f, durationMillis = 150L)
        }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithTag("reader-viewer-redraw-badge").fetchSemanticsNodes().isEmpty())
    }

    @Test fun quickSheetFromViewerHidesFullscreenCellAndKeepsCoreActions() {
        val art = sampleArt()
        val image = ReaderPageImage(
            imagePath = art.imagePath,
            chapterIndex = 1,
            charOffset = 20,
            illustrationId = art.id,
            sourceOffset = 20
        )
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
                ReaderArtQuickSheet(
                    image = image,
                    art = art,
                    palette = readerPalette(ReaderTheme.PAPER, systemDark = false),
                    onDismiss = {},
                    onQuickEdit = {},
                    onLocate = {},
                    onRemove = {},
                    onSetCover = {},
                    onRedrawInPlace = {},
                    onEditInPlace = {},
                    onOpenStudioPolish = {}
                )
            }
        }
        compose.waitForIdle()

        // Fullscreen cell must be hidden when already in viewer.
        assertTrue(compose.onAllNodesWithTag("reader-art-quick-viewer").fetchSemanticsNodes().isEmpty())
        // High-frequency 4-cell primary toolbar: Prompt | Locate | Studio Polish | Save.
        compose.onNodeWithTag("reader-art-inline-redraw").assertIsDisplayed()
        compose.onNodeWithTag("reader-art-inline-edit").assertIsDisplayed()
        compose.onNodeWithTag("reader-art-quick-prompt").assertIsDisplayed()
        compose.onNodeWithTag("reader-art-quick-locate").assertIsDisplayed()
        compose.onNodeWithTag("reader-art-open-studio-polish").assertIsDisplayed()
        compose.onNodeWithTag("reader-art-compact-save").assertIsDisplayed()
        compose.onNodeWithTag("reader-art-quick-精画").assertIsDisplayed()
        compose.onNodeWithTag("reader-art-quick-detach").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("reader-art-quick-delete").performScrollTo().assertIsDisplayed()
        // Low-frequency Share / Set Cover are folded inside "more".
        assertTrue(compose.onAllNodesWithTag("reader-art-compact-share").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithTag("reader-art-set-cover").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag("reader-art-more-section").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("reader-art-compact-share").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("reader-art-set-cover").performScrollTo().assertIsDisplayed()
        assertEquals(1, compose.onAllNodesWithTag("reader-art-quick-locate").fetchSemanticsNodes().size)
    }

    @Test fun quickSheetFromReaderBodyHidesFullscreenCellAndShowsLocateInToolbar() {
        val art = sampleArt()
        val image = ReaderPageImage(
            imagePath = art.imagePath,
            chapterIndex = 1,
            charOffset = 20,
            illustrationId = art.id,
            sourceOffset = 20
        )
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
                ReaderArtQuickSheet(
                    image = image,
                    art = art,
                    palette = readerPalette(ReaderTheme.PAPER, systemDark = false),
                    onDismiss = {},
                    onQuickEdit = {},
                    onLocate = {},
                    onRemove = {},
                    onSetCover = {},
                    onOpenStudioPolish = {}
                )
            }
        }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithTag("reader-art-quick-viewer").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag("reader-art-quick-prompt").assertIsDisplayed()
        compose.onNodeWithTag("reader-art-quick-locate").assertIsDisplayed()
        compose.onNodeWithTag("reader-art-open-studio-polish").assertIsDisplayed()
        compose.onNodeWithTag("reader-art-compact-save").assertIsDisplayed()
    }

    private fun sampleArt() = IllustrationEntity(
        id = 10L,
        bookId = 1L,
        chapterIndex = 1,
        charOffset = 20,
        sourceText = "雨檐下她回望温暖的玄关灯光",
        prompt = "1girl, silver hair, warm doorway light, rainy night",
        imagePath = "/tmp/viewer-1.png",
        createdByPersonaId = null,
        createdAt = 1000L
    )
}
