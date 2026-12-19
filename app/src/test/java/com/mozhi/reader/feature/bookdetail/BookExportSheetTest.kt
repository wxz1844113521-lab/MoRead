package com.mozhi.reader.feature.bookdetail

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.R
import com.mozhi.reader.feature.illustrationexport.EpubExportChapterInput
import com.mozhi.reader.feature.illustrationexport.EpubExportEstimateSource
import com.mozhi.reader.feature.illustrationexport.EpubExportIllustrationInput
import com.mozhi.reader.feature.illustrationexport.EpubExportOptions
import com.mozhi.reader.feature.illustrationexport.EpubExportSizeEstimator
import com.mozhi.reader.feature.illustrationexport.EpubImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w412dp-h1600dp-mdpi")
class BookExportSheetTest {
    @get:Rule val compose = createComposeRule()
    private val context: Application = ApplicationProvider.getApplicationContext()

    private val source = EpubExportEstimateSource(
        chapters = listOf(EpubExportChapterInput(0, 1200), EpubExportChapterInput(1, 900)),
        illustrations = listOf(
            EpubExportIllustrationInput(chapterIndex = 0, charOffset = 24, fileSizeBytes = 300_000L, mediaType = "image/png"),
            EpubExportIllustrationInput(chapterIndex = 1, charOffset = 40, fileSizeBytes = 500_000L, mediaType = "image/jpeg")
        )
    )

    private fun setContent(
        source: EpubExportEstimateSource? = this.source,
        onEpub: () -> Unit = {},
        onAlbum: () -> Unit = {},
        onPortable: () -> Unit = {},
        onImportPreview: () -> Unit = {},
        onEpubWithOptions: ((EpubExportOptions) -> Unit)? = null,
        onEpubOptionsChange: ((EpubExportOptions) -> Unit)? = null
    ) {
        compose.setContent {
            MaterialTheme {
                Surface {
                    BookExportSheetContent(
                        onEpub = onEpub,
                        onAlbum = onAlbum,
                        onPortable = onPortable,
                        onImportPreview = onImportPreview,
                        chapterCount = 2,
                        epubEstimateSource = source,
                        onEpubWithOptions = onEpubWithOptions,
                        onEpubOptionsChange = onEpubOptionsChange
                    )
                }
            }
        }
    }

    @Test fun chosenFormatAndTitlePageToggleReachEpubExport() {
        var exported: EpubExportOptions? = null
        var lastChanged: EpubExportOptions? = null
        setContent(
            onEpubWithOptions = { exported = it },
            onEpubOptionsChange = { lastChanged = it }
        )

        compose.onNodeWithTag("book-export-epub-primary").assertIsDisplayed()
        compose.onNodeWithText("PNG").performClick()
        assertEquals(EpubImageFormat.PNG, lastChanged?.imageFormat)

        compose.onNodeWithTag("book-export-epub-primary").performClick()
        val result = exported
        assertNotNull(result)
        assertEquals(EpubImageFormat.PNG, result?.imageFormat)
        assertTrue(result!!.includeCoverAndTitlePage)

        compose.onNodeWithTag("book-export-epub-primary").assertIsDisplayed()
        compose.onNodeWithText("JPEG").performClick()
        compose.onNodeWithText("高清（92）").performClick()
        compose.onNodeWithTag("book-export-epub-primary").performClick()
        val jpegResult = exported
        assertEquals(EpubImageFormat.JPEG, jpegResult?.imageFormat)
        assertEquals(92, jpegResult?.jpegQuality?.quality)
    }

    @Test fun estimateShowsRealSizeAndCountOnlyWhenSourceExists() {
        setContent(source = source)

        val expected = EpubExportSizeEstimator.estimate(source, options = EpubExportOptions())
        compose.onNodeWithTag("book-export-estimate").assertIsDisplayed()
        compose.onNodeWithText(
            context.getString(R.string.book_export_estimate_summary, expected.formattedSize, expected.illustrationCount)
        ).assertIsDisplayed()
        compose.onNodeWithText(
            context.getString(R.string.book_export_estimate_unavailable)
        ).assertDoesNotExist()
    }

    @Test fun missingEstimateSourceRendersNoFakeProgressBar() {
        setContent(source = null)

        assertEquals(0, compose.onAllNodesWithTag("book-export-estimate").fetchSemanticsNodes().size)
        compose.onNodeWithText(context.getString(R.string.book_export_estimate_unavailable)).assertDoesNotExist()
    }

    @Test fun primaryEpubIsSingleMainActionAndSecondaryItemsStayLists() {
        var album = 0
        var portable = 0
        var preview = 0
        setContent(
            onAlbum = { album++ },
            onPortable = { portable++ },
            onImportPreview = { preview++ }
        )

        compose.onNodeWithTag("book-export-epub-primary").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.v133_book_export_album_desc)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.v133_book_export_portable_desc)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.v133_book_export_preview_desc)).assertIsDisplayed()
        compose.onNodeWithTag("book-export-album").performClick()
        compose.onNodeWithTag("book-export-portable").performClick()
        compose.onNodeWithTag("book-export-preview").performClick()
        assertEquals(1, album)
        assertEquals(1, portable)
        assertEquals(1, preview)
        // 旧版矛盾说明「章节范围暂导出全书」不再出现在弹层里。
        compose.onNodeWithText("章节范围暂导出全书", substring = true).assertDoesNotExist()
    }

    @Test fun legacyOnEpubFallbackStillWorksWithoutOptionsCallback() {
        var epub = 0
        setContent(onEpub = { epub++ }, onEpubWithOptions = null)
        compose.onNodeWithTag("book-export-epub-primary").performClick()
        assertEquals(1, epub)
        assertFalse(compose.onAllNodesWithTag("book-export-sheet").fetchSemanticsNodes().isEmpty())
    }
}