package com.mozhi.reader.feature.reader

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ImageRecipeCodec
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.ReaderInlineArtPrompts
import com.mozhi.reader.ai.media.ReferenceKind
import com.mozhi.reader.ai.media.ReferenceSpec
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImagePurpose
import com.mozhi.reader.ui.theme.MoReadTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test fun inlineRecipePreservesStyleAndRefsByDefaultAndClearsOnStyleSwap() {
        val baseRecipe = ImageRecipe(
            style = StyleSpec(
                presetId = "watercolor-01",
                natural = "soft watercolor",
                tags = "watercolor, delicate ink",
                negative = "bad hands",
                fixedPositive = "masterpiece, ink wash",
                referenceIds = listOf("style-ref-1")
            ),
            purpose = ImagePurpose.INLINE,
            cast = listOf(LookSpec(id = "look-1", characterKey = "lin", name = "Lin")),
            references = listOf(ReferenceSpec(assetId = "char-ref-1", kind = ReferenceKind.CHARACTER, characterKey = "lin")),
            generationChannelPresetId = "nai-v5-preset",
            generationChannelBound = true,
            generationChannelConfigHash = "hash-123"
        )
        val art = IllustrationEntity(
            id = 1L, bookId = 2L, imagePath = "a.png", prompt = "1girl, snow",
            recipeJson = ImageRecipeCodec.json.encodeToString(ImageRecipe.serializer(), baseRecipe), createdAt = 1L
        )
        val kept = ReaderInlineArtPrompts.inlineRecipeFor(art, "1girl, night", "lowres", preserveStyleAndRefs = true)
        assertEquals("1girl, night", kept.promptOverride)
        assertEquals("lowres", kept.style.negative)
        assertEquals(listOf("style-ref-1"), kept.style.referenceIds)
        assertEquals("masterpiece, ink wash", kept.style.fixedPositive)
        assertEquals(1, kept.cast.size)
        assertEquals(1, kept.references.size)
        assertEquals("nai-v5-preset", kept.generationChannelPresetId)
        assertTrue(kept.generationChannelBound)
        assertEquals("hash-123", kept.generationChannelConfigHash)

        val swapped = ReaderInlineArtPrompts.inlineRecipeFor(art, "1girl, oil painting", "lowres", preserveStyleAndRefs = false)
        assertTrue(swapped.style.referenceIds.isEmpty())
        assertEquals("", swapped.style.fixedPositive)
        assertTrue(swapped.cast.isEmpty())
        assertTrue(swapped.references.isEmpty())
        assertNull(swapped.generationChannelPresetId)
        assertFalse(swapped.generationChannelBound)
    }

    private fun render(content: @Composable () -> Unit) {
        compose.setContent { MoReadTheme { Box(Modifier.fillMaxSize()) { content() } } }
    }

    @Test fun chineseFirstSheetLoadsDescriptionAndSubmitsChineseOrAdvancedManual() {
        var chineseSubmitted: Pair<String, String>? = null
        var manualSubmitted: Pair<String, String>? = null
        var dismissed = 0
        render {
            ReaderArtInlineEditSheet(
                art = art(), palette = palette, busy = false,
                onDismiss = { dismissed++ },
                onSubmitManual = { positive, negative, _ -> manualSubmitted = positive to negative },
                onSubmitAi = { _, _ -> },
                loadChineseDescription = { "雪夜里的白发少女站在廊灯下" },
                onSubmitChinese = { zh, neg, _ -> chineseSubmitted = zh to neg }
            )
        }
        compose.onNodeWithTag("reader-art-inline-edit-sheet").assertIsDisplayed()
        compose.onNodeWithTag("reader-art-inline-zh-description").assertIsDisplayed()
        compose.onNodeWithTag("reader-art-inline-positive").assertDoesNotExist()
        compose.onNodeWithTag("reader-art-inline-zh-description").performTextReplacement("雪夜里微笑的白发少女")
        compose.onNodeWithTag("reader-art-inline-zh-submit").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals("雪夜里微笑的白发少女" to "text, watermark, lowres", chineseSubmitted)
            assertEquals(1, dismissed)
        }

        // Expand advanced English prompt section
        compose.onNodeWithTag("reader-art-inline-advanced-toggle").performScrollTo().performClick()
        compose.onNodeWithTag("reader-art-inline-positive").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("reader-art-inline-positive").performTextReplacement("1girl, night rain")
        compose.onNodeWithTag("reader-art-inline-negative").performScrollTo().performTextReplacement("lowres")
        compose.onNodeWithTag("reader-art-inline-manual-submit").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals("1girl, night rain" to "lowres", manualSubmitted)
        }
    }

    @Test fun sheetQuickChipForwardsAiTweak() {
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
        compose.onNodeWithTag("reader-art-inline-quick-换表情").performScrollTo().performClick()
        compose.onNodeWithTag("reader-art-inline-zh-submit").performScrollTo().performClick()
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
