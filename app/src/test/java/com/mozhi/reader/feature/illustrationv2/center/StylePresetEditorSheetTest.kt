package com.mozhi.reader.feature.illustrationv2.center

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.StylePresetStore
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w412dp-h1600dp-mdpi")
class StylePresetEditorSheetTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val temporary = TemporaryFolder()

    private val context: Application = ApplicationProvider.getApplicationContext()

    private fun setEditor(
        initial: StylePreset,
        isNew: Boolean = false,
        currentDefaults: StylePresetSchemeDefaults? = null,
        onDismiss: () -> Unit = {},
        onSave: (StylePreset) -> Unit
    ) {
        compose.setContent {
            MaterialTheme {
                Surface {
                    StylePresetEditorContent(
                        initial = initial,
                        isNew = isNew,
                        busy = false,
                        failed = false,
                        currentDefaults = currentDefaults,
                        onDismiss = onDismiss,
                        onSave = onSave
                    )
                }
            }
        }
    }

    @Test fun newPresetRequiresTextAndInfersNameFromFirstArtist() {
        var saved: StylePreset? = null
        setEditor(
            initial = StylePreset(id = "custom-new", name = "", builtIn = false),
            isNew = true,
            onSave = { saved = it }
        )

        compose.onNodeWithTag("style-preset-save").assertIsNotEnabled()
        compose.onNodeWithTag("style-preset-field-artist")
            .performTextReplacement(" 0.8::artist:mist painter::, ink wash ")
        compose.onNodeWithTag("style-preset-field-note").performTextReplacement(" 适合雨夜 ")
        compose.onNodeWithTag("style-preset-field-negative").performTextReplacement(" text, watermark ")
        compose.onNodeWithTag("style-preset-save").assertIsEnabled().performClick()

        val actual = checkNotNull(saved)
        assertEquals("mist painter", actual.name)
        assertEquals("0.8::artist:mist painter::, ink wash", actual.artistTags)
        assertEquals("", actual.styleTags)
        assertEquals("适合雨夜", actual.note)
        assertEquals("text, watermark", actual.negativeTags)
        assertNull(actual.boundSize)
        assertFalse(actual.builtIn)
    }

    @Test fun editingLegacyPresetMergesArtistAndStyleTagsIntoArtistField() {
        var saved: StylePreset? = null
        val initial = StylePreset(
            id = "custom-old",
            name = "Old",
            artistTags = "ink wash, paper",
            styleTags = "paper, soft light",
            negativeTags = "text",
            recommendedAspect = "2:3",
            note = "旧备注",
            boundModel = "nai-diffusion-4-5-full",
            boundSteps = 28,
            boundScale = 5.5f,
            boundSampler = "k_euler_ancestral"
        )
        setEditor(initial = initial, isNew = false, onSave = { saved = it })

        compose.onNodeWithText(context.getString(R.string.style_preset_edit)).assertIsDisplayed()
        compose.onNodeWithTag("style-preset-save").performClick()

        val actual = checkNotNull(saved)
        assertEquals("ink wash, paper, soft light", actual.artistTags)
        assertEquals("", actual.styleTags)
        assertEquals("Old", actual.name)
        assertEquals("text", actual.negativeTags)
        assertEquals("旧备注", actual.note)
        assertNull(actual.recommendedAspect)
        assertEquals("832x1216", actual.boundSize)
        assertEquals("nai-diffusion-4-5-full", actual.boundModel)
        assertEquals(28, actual.boundSteps)
        assertEquals(5.5f, actual.boundScale!!, 0.001f)
        assertEquals("k_euler_ancestral", actual.boundSampler)
    }

    @Test fun bindingStartsCollapsedAndFillCurrentCopiesSchemeDefaultsIncludingSize() {
        var saved: StylePreset? = null
        val defaults = StylePresetSchemeDefaults(
            model = "nai-diffusion-4-5-full",
            sampler = "k_dpmpp_2m",
            steps = 28,
            scale = 5.5f,
            size = "1536x1024"
        )
        setEditor(
            initial = StylePreset(id = "custom-fill", name = "Fill", artistTags = "ink wash"),
            currentDefaults = defaults,
            onSave = { saved = it }
        )

        val followLabel = context.getString(R.string.style_preset_binding_summary_follow)
        compose.onNodeWithTag("style-preset-binding-summary", useUnmergedTree = true)
            .assertTextEquals(followLabel)
        compose.onNodeWithTag("style-preset-field-bound-model").assertDoesNotExist()
        compose.onNodeWithTag("style-preset-binding-toggle").performClick()
        compose.onNodeWithTag("style-preset-field-bound-model").assertIsDisplayed()
        compose.onNodeWithTag("style-preset-field-bound-steps").assertIsDisplayed()
        compose.onNodeWithTag("style-preset-field-bound-scale").assertIsDisplayed()

        compose.onNodeWithTag("style-preset-fill-current").performClick()
        val expectedSummary = listOf(
            "NAI 4.5",
            context.getString(R.string.style_preset_summary_steps, 28),
            context.getString(R.string.style_preset_summary_cfg, "5.5")
        ).joinToString(" · ")
        compose.onNodeWithTag("style-preset-binding-summary", useUnmergedTree = true)
            .assertTextEquals(expectedSummary)
        compose.onNodeWithTag("style-preset-size-custom").assertIsDisplayed()
        compose.onNodeWithTag("style-preset-field-size-custom").assertIsDisplayed()
        compose.onNodeWithTag("style-preset-save").performClick()

        val actual = checkNotNull(saved)
        assertEquals("nai-diffusion-4-5-full", actual.boundModel)
        assertEquals("k_dpmpp_2m", actual.boundSampler)
        assertEquals(28, actual.boundSteps)
        assertEquals(5.5f, actual.boundScale!!, 0.001f)
        assertEquals("1536x1024", actual.boundSize)
    }

    @Test fun clearAllClearsBindingFieldsButKeepsPresetText() {
        var saved: StylePreset? = null
        val initial = StylePreset(
            id = "custom-clear",
            name = "Clear",
            artistTags = "ink",
            boundModel = "nai-diffusion-5-full",
            boundSteps = 20,
            boundScale = 4f,
            boundSampler = "k_euler",
            boundSize = "1024x1024"
        )
        setEditor(initial = initial, onSave = { saved = it })

        compose.onNodeWithTag("style-preset-binding-toggle").performClick()
        compose.onNodeWithTag("style-preset-clear-binding").performClick()
        compose.onNodeWithTag("style-preset-binding-summary", useUnmergedTree = true)
            .assertTextEquals(context.getString(R.string.style_preset_binding_summary_follow))
        compose.onNodeWithTag("style-preset-save").performClick()

        val actual = checkNotNull(saved)
        assertNull(actual.boundModel)
        assertNull(actual.boundSteps)
        assertNull(actual.boundScale)
        assertNull(actual.boundSampler)
        assertEquals("1024x1024", actual.boundSize)
        assertEquals("ink", actual.artistTags)
        assertEquals("Clear", actual.name)
    }

    @Test fun sizePillsStayOnASingleScrollableRow() {
        setEditor(
            initial = StylePreset(id = "custom-row", name = "Row", artistTags = "ink"),
            onSave = {}
        )

        val row = compose.onNodeWithTag("style-preset-size-row").assertExists()
        row.assert(hasScrollAction())
        val tops = listOf("follow", "832x1216", "1216x832", "1024x1024", "custom").map { suffix ->
            compose.onNodeWithTag("style-preset-size-$suffix")
                .getUnclippedBoundsInRoot().top.value.toInt()
        }
        assertEquals(1, tops.distinct().size)
    }

    @Test fun sizePillsAndCustomInputNormalizeToPixelSizes() {
        var saved: StylePreset? = null
        setEditor(
            initial = StylePreset(id = "custom-size", name = "Size", artistTags = "ink"),
            onSave = { saved = it }
        )

        compose.onNodeWithTag("style-preset-field-size-custom").assertDoesNotExist()
        compose.onNodeWithTag("style-preset-size-1216x832").performClick()
        compose.onNodeWithTag("style-preset-save").performClick()
        assertEquals("1216x832", saved!!.boundSize)

        compose.onNodeWithTag("style-preset-size-custom").performScrollTo().performClick()
        compose.onNodeWithTag("style-preset-field-size-custom").performTextReplacement("1024×1536")
        compose.onNodeWithTag("style-preset-save").performClick()
        assertEquals("1024x1536", saved!!.boundSize)

        compose.onNodeWithTag("style-preset-size-custom").performScrollTo().performClick()
        compose.onNodeWithTag("style-preset-field-size-custom").performTextReplacement(" 1536X1024 ")
        compose.onNodeWithTag("style-preset-save").performClick()
        assertEquals("1536x1024", saved!!.boundSize)

        compose.onNodeWithTag("style-preset-size-follow").performScrollTo().performClick()
        compose.onNodeWithTag("style-preset-save").performClick()
        assertNull(saved!!.boundSize)
    }

    @Test fun sectionAllowsEditingAndDeletingSeededPresetAndRestoresDefaults() {
        val store = StylePresetStore(File(temporary.root, "style-presets-v1.json"))
        assertEquals(4, store.presets().size)
        compose.setContent {
            MaterialTheme {
                Surface {
                    StylePresetSection(
                        bookId = 7L,
                        store = store,
                        enabled = true,
                        currentDefaults = null,
                        onStyleChanged = {}
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag("style-preset-more-builtin-ink-xianxia").performClick()
        compose.onNodeWithTag("style-preset-edit-builtin-ink-xianxia").assertIsEnabled().assertIsDisplayed()
        compose.onNodeWithTag("style-preset-duplicate-builtin-ink-xianxia").assertIsDisplayed()
        compose.onNodeWithTag("style-preset-delete-builtin-ink-xianxia").assertIsEnabled().performClick()
        compose.onNodeWithTag("style-preset-delete-confirm").performClick()
        compose.waitUntil(5_000) { store.presets().size == 3 }
        assertFalse(store.presets().any { it.id == "builtin-ink-xianxia" })

        compose.onNodeWithTag("style-preset-restore-defaults").assertIsDisplayed().performClick()
        compose.waitUntil(5_000) { store.presets().size == 4 }
        assertTrue(store.presets().any { it.id == "builtin-ink-xianxia" })
    }
}