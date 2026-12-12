package com.mozhi.reader.feature.illustration

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.core.database.entity.ImageStyleTemplateEntity
import com.mozhi.reader.core.media.*
import com.mozhi.reader.ui.theme.MoReadTheme
import kotlinx.serialization.encodeToString
import com.mozhi.reader.ai.media.ImageRecipeCodec
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w320dp-h640dp")
class ImageWorkflowUiTest {
    @get:Rule val compose = createComposeRule()
    private val model = ImageApiPreset("long-model", "A deliberately long model configuration name for a narrow phone",
        ImageApiProvider.NOVELAI, ImageProviderProfile(model = "nai-diffusion-4-5-full"))

    @Test fun dismissingTentativeModelSelectionDoesNotApplyOrSave() {
        var applied = 0
        var dismissed = 0
        compose.setContent { MoReadTheme { ImageSchemePicker(StudioState(apiPresets = listOf(model)),
            { dismissed++ }, { applied++ }) } }
        compose.onNodeWithText(model.name, substring = true).performClick()
        compose.onNodeWithText("Close").performClick()
        assertEquals(1, dismissed)
        assertEquals(0, applied)
    }

    @Test fun currentBackendOpensLocalPickerAndKeepsTheReaderPanel() {
        var settings = 0
        compose.setContent { MoReadTheme {
            Box(Modifier.width(320.dp).height(600.dp)) {
                ImageGenerationPanel(StudioState(loading = false, configured = true, backend = "Existing model",
                    source = "A small scene", apiPresets = listOf(model)), StudioActions(settings = { settings++ }))
            }
        } }
        compose.onNodeWithText("Existing model", substring = true).performClick()
        compose.onNodeWithTag("image-scheme-picker").assertIsDisplayed()
        compose.onNodeWithText(model.name, substring = true).assertIsDisplayed()
        assertEquals(0, settings)
    }

    @Test fun existingTemplateIsSelectableAndDraftReplacementStaysOptIn() {
        val saved = StyleSpec(natural = "legacy watercolor", tags = "ink", negative = "blur", referenceIds = listOf("reference"))
        var result: ImageSchemeSelection? = null
        compose.setContent { MoReadTheme { ImageSchemePicker(StudioState(promptDirty = true,
            styleTemplates = listOf(ImageStyleTemplateEntity("legacy", "Legacy preset",
                ImageRecipeCodec.json.encodeToString(saved), 1))), {}, { result = it }) } }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Legacy preset"))
        compose.onNodeWithText("Legacy preset").performClick()
        compose.onNodeWithText("Apply to this image").performClick()
        assertEquals(saved.copy(sourceTemplateId = "legacy"), result?.style)
        assertFalse(result!!.replaceEditedPrompt)
        assertFalse(result!!.saveCategoryDefault)
    }

    @Test fun emptyWorkshopHasCategoryChoicesAndImportGuidance() {
        compose.setContent { MoReadTheme { LazyColumn(Modifier.width(320.dp)) {
            workshopHome(StudioState(loading = false), StudioActions()) { _, _ -> }
        } } }
        compose.onNodeWithText("Background").assertIsDisplayed().performClick()
        compose.onNodeWithText("Scene CG", substring = false).assertIsDisplayed()
        compose.onNodeWithText("Import a novel to get started.").assertIsDisplayed()
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h480dp")
    fun shortWindowKeepsLongPresetSelectionAndApplyReachable() {
        var result: ImageSchemeSelection? = null
        val presets = (1..12).map { ImageStyleTemplateEntity("$it", "Saved preset $it with a long descriptive name",
            ImageRecipeCodec.json.encodeToString(StyleSpec(natural = "style $it")), 1) }
        compose.setContent { MoReadTheme { ImageSchemePicker(StudioState(styleTemplates = presets,
            apiPresets = listOf(model)), {}, { result = it }) } }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(presets.last().name))
        compose.onNodeWithText(presets.last().name).assertIsDisplayed().performClick()
        compose.onNodeWithText("Apply to this image").assertIsDisplayed().performClick()
        assertEquals("style 12", result?.style?.natural)
    }

    @Test fun categoryModelSelectionOnlyWritesTheActiveCategory() {
        var selected: Pair<ImageModelCategory, String?>? = null
        compose.setContent { MoReadTheme { LazyColumn(Modifier.width(320.dp)) {
            workshopHome(StudioState(loading = false, apiPresets = listOf(model)),
                StudioActions(setCategoryModel = { category, id -> selected = category to id })) { _, _ -> }
        } } }
        compose.onNodeWithText("Character sprite").performClick()
        compose.onNodeWithText("Category default model").performClick()
        compose.onNodeWithText(model.name, substring = true).assertIsDisplayed().performClick()
        assertEquals(ImageModelCategory.SPRITE to model.id, selected)
    }
}
