package com.mozhi.reader.feature.settings

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.media.*
import com.mozhi.reader.ui.theme.MoReadTheme
import io.mockk.*
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w411dp-h891dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageServiceNavigationTest {
    @get:Rule val compose = createComposeRule()
    private fun model() = mockk<ImageGenSettingsViewModel>(relaxed = true).apply {
        coEvery { flushPendingWrites(any()) } returns true
        coEvery { imageToImageCapability(any()) } returns true
        every { setModel(any()) } returns CompletableDeferred(true)
        every { saveApiKey(any()) } returns CompletableDeferred(true)
        every { clearApiKey() } returns CompletableDeferred(true)
    }
    private val settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full")
    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    @Test fun homeIsCompactAndHasNoRoutingTabsOrSaveBar() {
        val vm = model()
        compose.setContent { MoReadTheme { ImageGenSettingsContent(ImageGenSettingsUiState(isLoaded = true,
            settings = settings, hasApiKey = true), {}, vm) } }
        compose.onNodeWithTag("image-service-home").assertIsDisplayed()
        compose.onNodeWithTag("image-service-model").assertIsDisplayed()
        compose.onNodeWithTag("image-api-tabs").assertDoesNotExist()
        compose.onNodeWithTag("image-dispatch-settings").assertDoesNotExist()
        compose.onNodeWithTag("image-settings-save-bar").assertDoesNotExist()
        screenshot("home")
    }

    @Test fun modelEditCancelsWithoutChangingTheConfiguration() {
        val vm = model()
        compose.setContent { MoReadTheme { ImageGenSettingsContent(ImageGenSettingsUiState(settings = settings), {}, vm) } }
        compose.onNodeWithTag("image-service-model").performClick()
        compose.onNode(hasSetTextAction() and hasText(text(R.string.image_model_label))).performTextReplacement("new-model")
        screenshot("model-sheet")
        compose.onNodeWithText(text(R.string.image_model_close)).performClick()
        compose.onNodeWithTag("image-service-home").assertIsDisplayed()
        verify(exactly = 0) { vm.setModel(any()) }
        verify(exactly = 0) { vm.testGenerate() }
    }

    @Test fun modelApplyUsesTheExistingSettingsQueueAndReturnsHome() {
        val vm = model()
        compose.setContent { MoReadTheme { ImageGenSettingsContent(ImageGenSettingsUiState(settings = settings), {}, vm) } }
        compose.onNodeWithTag("image-service-model").performClick()
        compose.onNode(hasSetTextAction() and hasText(text(R.string.image_model_label))).performTextReplacement("new-model")
        compose.onNodeWithText(text(R.string.image_service_apply_model)).performClick()
        compose.waitForIdle()
        verify(exactly = 1) { vm.setModel("new-model") }
        compose.onNodeWithText(text(R.string.image_service_apply_model)).assertDoesNotExist()
    }

    @Test fun providerChoiceIsAnOverlayAndKeepsTheOuterNavigation() {
        var exits = 0
        val vm = model()
        compose.setContent { MoReadTheme { ImageGenSettingsContent(ImageGenSettingsUiState(settings = settings), { exits++ }, vm) } }
        compose.onNodeWithTag("image-service-provider").performClick()
        screenshot("provider-sheet")
        compose.onNodeWithTag("image-service-provider-GEMINI").performScrollTo().performClick()
        compose.waitForIdle()
        verify(exactly = 1) { vm.setProvider(ImageApiProvider.GEMINI) }
        assertEquals(0, exits)
        compose.onNodeWithTag("image-service-home").assertIsDisplayed()
    }

    @Test fun keyEditorStartsEmptyAndSavesOnlyOnExplicitAction() {
        val vm = model()
        compose.setContent { MoReadTheme { ImageGenSettingsContent(ImageGenSettingsUiState(settings = settings, hasApiKey = true), {}, vm) } }
        compose.onNodeWithTag("image-service-key").performClick()
        val editor = compose.onNode(hasSetTextAction() and hasText(text(R.string.image_service_key_new)))
        editor.assertTextContains("")
        screenshot("key-sheet")
        editor.performTextInput("test-only-key")
        compose.onNodeWithText(text(R.string.image_service_key_save)).performClick()
        compose.waitForIdle()
        verify(exactly = 1) { vm.saveApiKey("test-only-key") }
        compose.onNodeWithText(text(R.string.image_service_key_new)).assertDoesNotExist()
    }

    @Test fun savingsTogglesInPlaceAndCapabilityHasNoAction() {
        val vm = model()
        compose.setContent { MoReadTheme { ImageGenSettingsContent(ImageGenSettingsUiState(settings = settings.copy(freeTierOnly = false)), {}, vm) } }
        compose.onNodeWithTag("image-service-savings").performClick()
        compose.waitForIdle()
        verify(exactly = 1) { vm.setFreeTierOnly(true) }
        compose.onNodeWithTag("image-service-capability").assertHasNoClickAction()
        compose.onNodeWithText(text(R.string.image_service_img2img_supported)).assertIsDisplayed()
    }

    @Test fun advancedAndStorageAreSeparatePagesWithReturnToHome() {
        var exits = 0
        val vm = model()
        compose.setContent { MoReadTheme { ImageGenSettingsContent(ImageGenSettingsUiState(settings = settings), { exits++ }, vm,
            storageTabContent = { Text("test-storage-control") }) } }
        compose.onNodeWithTag("image-service-advanced").performScrollTo().performClick()
        compose.onNodeWithTag("image-service-home").assertDoesNotExist()
        compose.onNodeWithTag("image-settings-save-bar").assertIsDisplayed()
        screenshot("advanced")
        compose.onNodeWithText(text(R.string.image_service_save_current)).performClick()
        compose.waitForIdle()
        verify(exactly = 1) { vm.saveAllSettings() }
        compose.onNodeWithTag("image-service-back").performClick()
        compose.onNodeWithTag("image-service-storage").performScrollTo().performClick()
        compose.onNodeWithText("test-storage-control").assertIsDisplayed()
        compose.onNodeWithTag("image-settings-save-bar").assertDoesNotExist()
        compose.onNodeWithTag("image-service-back").performClick()
        compose.onNodeWithTag("image-service-home").assertIsDisplayed()
        assertEquals(0, exits)
    }

    @Test fun legacyStorageLinkAndRoutingLinkHaveCompatibleDestinations() {
        val vm = model()
        var tab by mutableStateOf(ImageApiSettingsTab.STORAGE)
        compose.setContent { MoReadTheme { ImageGenSettingsContent(ImageGenSettingsUiState(settings = settings), {}, vm,
            activeTab = tab, storageTabContent = { Text("test-storage-control") }) } }
        compose.onNodeWithText("test-storage-control").assertIsDisplayed()
        compose.runOnIdle { tab = ImageApiSettingsTab.ROUTING }
        compose.onNodeWithTag("image-service-home").assertIsDisplayed()
        compose.onNodeWithTag("image-api-tab-routing").assertDoesNotExist()
    }

    @Test fun providerChangeDoesNotResetTheAdvancedDestination() {
        val vm = model()
        var state by mutableStateOf(ImageGenSettingsUiState(settings = settings))
        compose.setContent { MoReadTheme { ImageGenSettingsContent(state, {}, vm) } }
        compose.onNodeWithTag("image-service-advanced").performScrollTo().performClick()
        compose.runOnIdle { state = state.copy(settings = state.settings.copy(provider = ImageApiProvider.GEMINI)) }
        compose.onNodeWithTag("image-settings-save-bar").assertIsDisplayed()
        compose.onNodeWithTag("image-service-home").assertDoesNotExist()
        compose.onNode(hasSetTextAction() and hasText("Base URL")).performScrollTo().assertIsDisplayed()
    }

    @Test fun narrowLargeTextHomeKeepsBothSubpagesReachable() {
        val vm = model()
        compose.setContent { MoReadTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.4f)) {
                Box(Modifier.width(320.dp)) { ImageGenSettingsContent(ImageGenSettingsUiState(settings = settings.copy(
                    model = "a-long-provider-model-name-with-many-different-versions-and-checkpoints")), {}, vm) }
            }
        } }
        compose.onNodeWithTag("image-service-advanced").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("image-service-storage").performScrollTo().assertIsDisplayed()
        screenshot("narrow-large-text")
    }

    @Test fun storagePageReusesExistingQualityControlsAndSavesInPlace() {
        val vm = model()
        var quality: ImageStorageQuality? = null
        compose.setContent { MoReadTheme { ImageGenSettingsContent(ImageGenSettingsUiState(settings = settings), {}, vm,
            storageTabContent = {
                com.mozhi.reader.feature.illustration.StorageQualitySection(
                    com.mozhi.reader.feature.illustration.StudioState(loading = false),
                    com.mozhi.reader.feature.illustration.StudioActions(storageQuality = { quality = it }))
            }) } }
        compose.onNodeWithTag("image-service-storage").performScrollTo().performClick()
        screenshot("storage")
        compose.onNodeWithTag("storage-quality-webp_high").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(ImageStorageQuality.WEBP_HIGH, quality)
        compose.onNodeWithTag("image-settings-save-bar").assertDoesNotExist()
    }

    @Test @Config(qualifiers = "en-rUS-w640dp-h360dp")
    fun englishShortWindowKeepsNavigationReachableWithEmptyConfiguration() {
        val vm = model()
        coEvery { vm.imageToImageCapability(any()) } returns null
        compose.setContent { MoReadTheme { ImageGenSettingsContent(ImageGenSettingsUiState(), {}, vm) } }
        compose.onNodeWithTag("image-service-model").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("image-service-advanced").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("image-service-storage").performScrollTo().assertIsDisplayed()
        screenshot("english-short-window")
    }

    private fun screenshot(name: String) = compose.runOnIdle {
        val view = WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 }
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val file = File("build/outputs/image-service-visual/$name.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}
