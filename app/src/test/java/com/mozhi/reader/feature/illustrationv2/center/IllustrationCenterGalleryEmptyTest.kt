package com.mozhi.reader.feature.illustrationv2.center

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.R
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w412dp-h1600dp-mdpi")
class IllustrationCenterGalleryEmptyTest {
    @get:Rule val compose = createComposeRule()
    private val context: Application = ApplicationProvider.getApplicationContext()

    @Test fun emptyGalleryShowsCompactIllustrationHintAndGoCreateAction() {
        var goCreate = 0
        val center = IllustrationCenterState(
            ready = true,
            bookId = 7L,
            chapterIndex = 2,
            bookTitle = "山河故人",
            chapterTitle = "第三章",
            gallery = emptyList()
        )
        compose.setContent {
            MaterialTheme {
                Surface {
                    IllustrationCenterGallerySection(
                        center = center,
                        viewModel = mockk(relaxed = true),
                        onGoCreate = { goCreate++ }
                    )
                }
            }
        }

        compose.onNodeWithTag("gallery-empty-state").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.v133_center_gallery_empty_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.v133_center_gallery_empty_desc)).assertIsDisplayed()
        compose.onNodeWithTag("gallery-empty-go-create").assertIsDisplayed().performClick()
        assertEquals(1, goCreate)
        compose.onNodeWithText(context.getString(R.string.iv2_center_gallery_empty)).assertDoesNotExist()
    }
}