package com.mozhi.reader.feature.illustration

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.database.entity.StudioMaterialEntity
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageProviderProfile
import com.mozhi.reader.feature.settings.ImageGenSettingsUiState
import com.mozhi.reader.feature.settings.ImageGenSettingsViewModel
import com.mozhi.reader.ui.theme.AppearanceSettings
import com.mozhi.reader.ui.theme.MoReadTheme
import com.mozhi.reader.ui.theme.ThemeMode
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w412dp-h892dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DrawingWorkshopScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun workshopSwitchesAllFourTabsAndEmbedsApiWithStorage() {
        val sampleMaterial = StudioMaterialEntity(
            id = "m1",
            bookId = null,
            name = "学院制服",
            kind = "OUTFIT",
            category = "OTHER",
            positive = "serafuku, pleated skirt, navy blazer, white ribbon",
            tags = "制服,校园",
            useCount = 3,
            createdAt = 1,
            updatedAt = 1
        )
        val secondMaterial = StudioMaterialEntity(
            id = "m2",
            bookId = null,
            name = "日常便服",
            kind = "OUTFIT",
            category = "OTHER",
            positive = "casual cardigan, denim skirt, sneakers",
            tags = "便服",
            useCount = 1,
            createdAt = 2,
            updatedAt = 2
        )
        val studioState = MutableStateFlow(
            StudioState(
                bookId = 0L,
                loading = false,
                materials = listOf(sampleMaterial, secondMaterial)
            )
        )
        val studioVm = mockk<ImageStudioViewModel>(relaxed = true)
        every { studioVm.state } returns studioState

        val apiState = MutableStateFlow(
            ImageGenSettingsUiState(
                isLoaded = true,
                hasApiKey = true,
                presets = listOf(
                    ImageApiPreset(
                        id = "primary",
                        name = "主渠道",
                        provider = ImageApiProvider.NOVELAI,
                        profile = ImageProviderProfile(
                            baseUrl = "https://primary.example",
                            model = "nai-diffusion-4-5-full"
                        )
                    ),
                    ImageApiPreset(
                        id = "relay-a",
                        name = "备用中转",
                        provider = ImageApiProvider.NOVELAI,
                        profile = ImageProviderProfile(
                            baseUrl = "https://relay-a.example",
                            model = "nai-diffusion-4-5-full"
                        )
                    )
                ),
                settings = ImageApiSettings(
                    provider = ImageApiProvider.NOVELAI,
                    model = "nai-diffusion-4.5-full",
                    size = "832x1216"
                )
            )
        )
        val apiVm = mockk<ImageGenSettingsViewModel>(relaxed = true)
        every { apiVm.uiState } returns apiState
        coEvery { apiVm.flushPendingWrites(any()) } returns true

        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
                DrawingWorkshopScreen(
                    onBack = {},
                    studioViewModel = studioVm,
                    apiViewModel = apiVm
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("全局素材与词库").assertIsDisplayed()
        compose.onNodeWithTag("material-card-m1").assertIsDisplayed()
        compose.onNodeWithTag("material-card-m2").assertIsDisplayed()
        compose.onNodeWithTag("workshop-status-bar").assertIsDisplayed()
        screenshot("workshop-materials-light")

        compose.onNodeWithText("宏规则").performClick()
        compose.onNodeWithText("提示词通道").performClick()
        compose.onNodeWithTag("workshop-tab-lexicon").performClick()
        compose.onNodeWithText("画风模板").performClick()
        compose.onNodeWithTag("workshop-tab-presets").performClick()
        compose.onNodeWithTag("workshop-status-bar").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("image-settings-form").assertIsDisplayed()
        compose.onNodeWithTag("image-settings-save-bar").assertIsDisplayed()
        compose.onNodeWithTag("image-api-tab-routing").performClick()
        compose.onNodeWithTag("image-settings-form")
            .performScrollToNode(hasTestTag("image-dispatch-settings"))
        compose.onNodeWithTag("image-dispatch-settings").assertIsDisplayed()
        compose.onNodeWithTag("image-dispatch-enabled").assertIsOff().performClick()
        verify { apiVm.setDispatchEnabled(true) }
        compose.onNodeWithTag("image-settings-form")
            .performScrollToNode(hasTestTag("image-api-tab-storage"))
        compose.onNodeWithTag("image-api-tab-storage").performClick()
        compose.onNodeWithTag("image-settings-form")
            .performScrollToNode(hasTestTag("storage-quality-original"))
        compose.onNodeWithTag("storage-quality-original").assertIsDisplayed()
        screenshot("workshop-api-light")
    }

    private fun screenshot(name: String) = compose.runOnIdle {
        val view = WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 }
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val file = File("build/outputs/drawing-workshop-visual/$name.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}
