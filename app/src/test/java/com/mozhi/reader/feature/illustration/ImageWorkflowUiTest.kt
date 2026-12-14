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
import com.mozhi.reader.ai.media.ImagePlanStatus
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

    @Test fun failedScenePlanningShowsRetryAndManualRecovery() {
        var retries = 0
        compose.setContent { MoReadTheme {
            ImageGenerationPanel(StudioState(loading = false, configured = true, source = "scene",
                recipe = com.mozhi.reader.ai.media.ImageRecipe(planStatus = ImagePlanStatus.DEGRADED_FALLBACK)),
                StudioActions(regeneratePrompt = { retries++ }))
        } }
        compose.onNodeWithTag("planning-recovery-card").assertIsDisplayed()
        compose.onNodeWithText("Retry preparation").performClick()
        assertEquals(1, retries)
        compose.onNodeWithText("Improve scene manually").assertIsDisplayed().performClick()
        compose.onNodeWithText("scene").assertIsDisplayed()
    }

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

    @Test fun styleEntryOpensOnlyThePresetPicker() {
        val presets = listOf(ImageStyleTemplateEntity("legacy", "Legacy preset",
            ImageRecipeCodec.json.encodeToString(StyleSpec(natural = "watercolor")), 1))
        compose.setContent { MoReadTheme { ImageSchemePicker(StudioState(apiPresets = listOf(model),
            styleTemplates = presets), {}, {}, initialSection = 1) } }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Legacy preset"))
        compose.onNodeWithText("Legacy preset").assertIsDisplayed()
        compose.onNodeWithText(model.name, substring = true).assertDoesNotExist()
        compose.onNodeWithText("Image preset").assertIsDisplayed()
    }

    @Test fun existingTemplateIsSelectableAndDraftReplacementStaysOptIn() {
        val saved = StyleSpec(natural = "legacy watercolor", tags = "ink", negative = "blur", referenceIds = listOf("reference"))
        var result: ImageSchemeSelection? = null
        compose.setContent { MoReadTheme { ImageSchemePicker(StudioState(promptDirty = true,
            styleTemplates = listOf(ImageStyleTemplateEntity("legacy", "Legacy preset",
                ImageRecipeCodec.json.encodeToString(saved), 1))), {}, { result = it }, initialSection = 1) } }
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
            apiPresets = listOf(model)), {}, { result = it }, initialSection = 1) } }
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

    @Test @Config(qualifiers = "zh-rCN")
    fun promptRewriteAndGenerationAreSeparateAndChineseFinalPromptCannotSubmit() {
        var rewrites = 0
        var generations = 0
        val state = mutableStateOf(StudioState(configured = true, promptEditMode = PromptEditMode.EXACT,
            promptChineseDraft = "改成夜景", promptOverride = "a quiet night"))
        compose.setContent { MoReadTheme {
            LazyColumn {
                item {
                    ImageRevisionEditor(state.value, StudioActions(
                        composeChinesePrompt = { rewrites++ }, translateEnglishPrompt = { rewrites++ },
                        generate = { generations++ }))
                }
            }
        } }
        compose.onNode(hasScrollAction()).performScrollToNode(hasTestTag("rewrite-prompt-only"))
        compose.onNodeWithTag("rewrite-prompt-only").performClick()
        assertEquals(1, rewrites)
        assertEquals(0, generations)
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("开始生图"))
        compose.onNodeWithText("开始生图").assertIsEnabled()

        state.value = state.value.copy(promptOverride = "月光下的山脉")
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("查看中文提示词"))
        compose.onNodeWithText("查看中文提示词").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("开始生图"))
        compose.onNodeWithText("开始生图").assertIsNotEnabled()
        assertEquals(2, rewrites)
        assertEquals(0, generations)
    }

    @Test @Config(qualifiers = "zh-rCN")
    fun emptyChinesePromptDisablesRewriteAction() {
        compose.setContent { MoReadTheme {
            ImageRevisionEditor(StudioState(configured = true, promptOverride = "a quiet night"), StudioActions())
        } }
        compose.onNodeWithTag("rewrite-prompt-only").assertIsNotEnabled()
    }
}
