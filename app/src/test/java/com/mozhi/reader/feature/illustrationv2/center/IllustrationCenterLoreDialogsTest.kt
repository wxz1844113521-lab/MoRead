package com.mozhi.reader.feature.illustrationv2.center

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.R
import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.lorebook.SelectiveLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class IllustrationCenterLoreDialogsTest {
    @get:Rule val compose = createComposeRule()

    private val context: Application = ApplicationProvider.getApplicationContext()

    @Test fun loreDialogParsesFieldsAndBlocksInvalidOrEmptyContent() {
        var saved: LoreEntry? = null
        val entry = LoreEntry(id = "lore", content = "")
        compose.setContent {
            MaterialTheme {
                Surface {
                    LoreEntryDialog(
                        entry = entry,
                        isNew = true,
                        currentBookId = 7L,
                        busy = false,
                        error = null,
                        onDismiss = {},
                        onSave = { saved = it }
                    )
                }
            }
        }

        compose.onNodeWithTag("lore-save").assertIsNotEnabled()
        compose.onNodeWithTag("lore-field-title").performScrollTo().performTextReplacement(" Rain cloak ")
        compose.onNodeWithTag("lore-field-content").performScrollTo()
            .performTextReplacement(" black cloak in the rain ")
        compose.onNodeWithTag("lore-field-order").performScrollTo().performTextReplacement("not-a-number")
        compose.onNodeWithTag("lore-save").assertIsNotEnabled()
        compose.onNodeWithText(context.getString(R.string.visual_lore_order_invalid)).assertIsDisplayed()

        compose.onNodeWithTag("lore-scope-global").performScrollTo().performClick()
        compose.onNodeWithTag("lore-field-keys").performScrollTo()
            .performTextReplacement("rain, moon\ncloak")
        compose.onNodeWithTag("lore-field-secondary-keys").performScrollTo()
            .performTextReplacement("night，wind")
        compose.onNodeWithTag("lore-logic-NOT_ANY")
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("lore-field-order").performScrollTo().performTextReplacement("12")
        compose.onNodeWithTag("lore-save").assertIsEnabled().performClick()

        val actual = checkNotNull(saved)
        assertEquals("Rain cloak", actual.title)
        assertEquals("black cloak in the rain", actual.content)
        assertEquals(LoreScope.GLOBAL, actual.scope)
        assertNull(actual.bookId)
        assertEquals(listOf("rain", "moon", "cloak"), actual.keys)
        assertEquals(listOf("night", "wind"), actual.secondaryKeys)
        assertEquals(SelectiveLogic.NOT_ANY, actual.selectiveLogic)
        assertEquals(12, actual.order)
    }

    @Test fun directorDialogValidatesNumbersAndSavesNormalizedValues() {
        var saved: DirectorPreset? = null
        val preset = DirectorPreset(
            id = "custom",
            name = "Draft",
            targetModelType = DirectorModelType.TAG,
            systemPrompt = "direct the scene",
            temperature = 0.7f,
            topP = 0.9f,
            maxTokens = 1024
        )
        compose.setContent {
            MaterialTheme {
                Surface {
                    DirectorPresetDialog(
                        preset = preset,
                        busy = false,
                        error = null,
                        onDismiss = {},
                        onSave = { saved = it }
                    )
                }
            }
        }

        compose.onNodeWithTag("director-field-temperature").performScrollTo()
            .performTextReplacement("3")
        compose.onNodeWithTag("director-preset-save").assertIsNotEnabled()
        compose.onNodeWithText(context.getString(R.string.director_preset_temperature_range))
            .assertIsDisplayed()

        compose.onNodeWithTag("director-field-name").performScrollTo()
            .performTextReplacement("  Cinematic tag director  ")
        compose.onNodeWithTag("director-type-NATURAL_LANGUAGE").performClick()
        compose.onNodeWithTag("director-field-system").performScrollTo()
            .performTextReplacement("  direct the current excerpt  ")
        compose.onNodeWithTag("director-field-prefill").performScrollTo()
            .performTextReplacement("  A scene of ")
        compose.onNodeWithTag("director-field-temperature").performScrollTo()
            .performTextReplacement("1.2")
        compose.onNodeWithTag("director-field-top-p").performScrollTo()
            .performTextReplacement("0.8")
        compose.onNodeWithTag("director-field-max-tokens").performScrollTo()
            .performTextReplacement("512")
        compose.onNodeWithTag("director-field-quality").performScrollTo()
            .performTextReplacement("  best quality  ")
        compose.onNodeWithTag("director-field-negative").performScrollTo()
            .performTextReplacement("  blurry  ")
        compose.onNodeWithTag("director-preset-save").assertIsEnabled().performClick()

        val actual = checkNotNull(saved)
        assertEquals("Cinematic tag director", actual.name)
        assertEquals(DirectorModelType.NATURAL_LANGUAGE, actual.targetModelType)
        assertEquals("direct the current excerpt", actual.systemPrompt)
        assertEquals("A scene of", actual.prefill)
        assertEquals(1.2f, actual.temperature!!)
        assertEquals(0.8f, actual.topP!!)
        assertEquals(512, actual.maxTokens)
        assertEquals("best quality", actual.qualityPrefix)
        assertEquals("blurry", actual.negativePrompt)
        assertEquals("custom", actual.id)
    }
}
