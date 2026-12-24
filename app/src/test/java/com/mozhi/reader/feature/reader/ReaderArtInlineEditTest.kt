package com.mozhi.reader.feature.reader

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.mozhi.reader.ai.media.ReaderInlineArtPrompts
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.ui.theme.MoReadTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReaderArtInlineEditTest {
    @get:Rule val compose = createComposeRule()

    private val palette = ReaderPalette(
        background = Color.White, onBackground = Color.Black, muted = Color.Gray,
        glass = Color.White, glassStrong = Color.White, glassBorder = Color.LightGray,
        accent = Color.Blue, accentContainer = Color.LightGray, onAccent = Color.White,
        scrim = Color.Black, isDark = false
    )

    @Test fun stripsFullWidthNotesIncludingNestedOnes() {
        assertEquals("1girl, ,snow", ReaderInlineArtPrompts.stripFullWidthNotes("1girl,（微笑备注）,snow"))
        assertEquals("cat\ndog", ReaderInlineArtPrompts.stripFullWidthNotes(" cat （外层（嵌套）尾） \n dog "))
        assertEquals("", ReaderInlineArtPrompts.stripFullWidthNotes("（只有备注）"))
    }

    @Test fun onlyNovelAiV5SupportsDirectChinese() {
        val v5 = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-5-full")
        val v45 = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full")
        val openAi = ImageApiSettings(provider = ImageApiProvider.OPENAI_IMAGES, model = "nai-diffusion-5-full")
        assertTrue(ReaderInlineArtPrompts.supportsDirectChinese(v5))
        assertFalse(ReaderInlineArtPrompts.supportsDirectChinese(v45))
        assertFalse(ReaderInlineArtPrompts.supportsDirectChinese(openAi))
        assertFalse(ReaderInlineArtPrompts.requiresTranslation(v5, "白发少女"))
        assertTrue(ReaderInlineArtPrompts.requiresTranslation(v45, "白发少女"))
        assertFalse(ReaderInlineArtPrompts.requiresTranslation(v45, "1girl, snow"))
    }

    @Test fun inlineRecipeDropsChannelBindingAndUsesEditedPrompt() {
        val art = IllustrationEntity(
            id = 1L, bookId = 2L, imagePath = "a.png", prompt = "old",
            recipeJson = "{}", createdAt = 1L
        )
        val recipe = ReaderInlineArtPrompts.inlineRecipeFor(art, "1girl, snow", "lowres")
        assertEquals("1girl, snow", recipe.promptOverride)
        assertEquals("lowres", recipe.style.negative)
        assertTrue(recipe.exactRequest)
        assertTrue(recipe.cast.isEmpty())
        assertTrue(recipe.references.isEmpty())
        assertFalse(recipe.automaticRouting)
        assertEquals(null, recipe.generationChannelPresetId)
    }

    private fun render(content: @Composable () -> Unit) {
        compose.setContent { MoReadTheme { Box(Modifier.fillMaxSize()) { content() } } }
    }

    @Test fun sheetForwardsManualEditAndDismisses() {
        var manual: Pair<String, String>? = null
        var dismissed = 0
        render {
            ReaderArtInlineEditSheet(
                art = art(), palette = palette, busy = false,
                onDismiss = { dismissed++ },
                onSubmitManual = { positive, negative, _ -> manual = positive to negative },
                onSubmitAi = { _, _ -> }
            )
        }
        compose.onNodeWithTag("reader-art-inline-edit-sheet").assertIsDisplayed()
        compose.onNodeWithTag("reader-art-inline-tab-ai").assertIsDisplayed().assertIsSelected()
        compose.onNodeWithTag("reader-art-inline-positive").assertDoesNotExist()
        compose.onNodeWithTag("reader-art-inline-tab-manual").performClick()
        compose.onNodeWithTag("reader-art-inline-positive").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("reader-art-inline-negative").assertDoesNotExist()
        compose.onNodeWithTag("reader-art-inline-positive").performTextReplacement("1girl, night rain （去备注）")
        compose.onNodeWithTag("reader-art-inline-negative-toggle").performScrollTo().performClick()
        compose.onNodeWithTag("reader-art-inline-negative").performScrollTo().performTextReplacement("lowres")
        compose.onNodeWithTag("reader-art-inline-manual-submit").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals("1girl, night rain （去备注）" to "lowres", manual)
            assertEquals(1, dismissed)
        }
    }

    @Test fun sheetSwitchesTabsWithoutSubmitting() {
        var manual = 0
        var ai = 0
        render {
            ReaderArtInlineEditSheet(
                art = art(), palette = palette, busy = false,
                onDismiss = {},
                onSubmitManual = { _, _, _ -> manual++ },
                onSubmitAi = { _, _ -> ai++ }
            )
        }
        compose.onNodeWithTag("reader-art-inline-instruction").assertIsDisplayed()
        compose.onNodeWithTag("reader-art-inline-ai-submit").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("reader-art-inline-tab-manual").performClick()
        compose.onNodeWithTag("reader-art-inline-tab-manual").assertIsSelected()
        compose.onNodeWithTag("reader-art-inline-manual-submit").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("reader-art-inline-tab-ai").performClick()
        compose.onNodeWithTag("reader-art-inline-tab-ai").assertIsSelected()
        compose.runOnIdle {
            assertEquals(0, manual)
            assertEquals(0, ai)
        }
    }

    @Test fun aiSubmitWorksWithoutFillingInstruction() {
        var submitted: String? = null
        var dismissed = 0
        render {
            ReaderArtInlineEditSheet(
                art = art(), palette = palette, busy = false,
                onDismiss = { dismissed++ },
                onSubmitManual = { _, _, _ -> },
                onSubmitAi = { text, _ -> submitted = text }
            )
        }
        compose.onNodeWithTag("reader-art-inline-tab-ai").assertIsSelected()
        compose.onNodeWithTag("reader-art-inline-ai-submit").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals("", submitted)
            assertEquals(1, dismissed)
        }
    }

    @Test fun sheetQuickChipFillsInstructionAndForwardsAiTweak() {
        var submitted = ""
        var dismissed = 0
        render {
            ReaderArtInlineEditSheet(
                art = art(), palette = palette, busy = false,
                onDismiss = { dismissed++ },
                onSubmitManual = { _, _, _ -> },
                onSubmitAi = { text, _ -> submitted = text }
            )
        }
        compose.onNodeWithTag("reader-art-inline-quick-换特写").performScrollTo().performClick()
        compose.onNodeWithTag("reader-art-inline-instruction").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("reader-art-inline-ai-submit").performScrollTo().performClick()
        compose.runOnIdle {
            assertTrue(submitted.isNotBlank())
            assertEquals(1, dismissed)
        }
    }

    @Test fun busySheetShowsRedrawingFeedback() {
        render {
            ReaderArtInlineEditSheet(
                art = art(), palette = palette, busy = true,
                onDismiss = {}, onSubmitManual = { _, _, _ -> }, onSubmitAi = { _, _ -> }
            )
        }
        compose.onNodeWithTag("reader-art-inline-edit-busy").assertIsDisplayed()
    }

    private fun art() = IllustrationEntity(
        id = 3L, bookId = 1L, chapterIndex = 0, charOffset = 10, textAnchorJson = "anchor",
        sourceText = "雪夜里的少女", imagePath = "art.png", prompt = "1girl, snow",
        recipeJson = "{}", createdAt = 1L
    )
}