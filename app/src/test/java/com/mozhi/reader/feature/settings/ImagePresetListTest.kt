package com.mozhi.reader.feature.settings

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.mozhi.reader.R
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageProviderProfile
import com.mozhi.reader.ui.theme.MoReadTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w320dp-h740dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImagePresetListTest {
    @get:Rule val compose = createComposeRule()
    private val presets = listOf(
        ImageApiPreset("first", "当前方案", ImageApiProvider.OPENAI_IMAGES, ImageProviderProfile(model = "image-model")),
        ImageApiPreset("second", "另一个名称很长的生图方案用于确认窄屏操作仍可点击", ImageApiProvider.OPENAI_IMAGES, ImageProviderProfile())
    )

    @Test fun pickerOffersIndependentActivateEditRenameAndDeleteActions() {
        var activated: String? = null
        var edited: String? = null
        var renamed: String? = null
        var deleted: String? = null
        compose.setContent { MoReadTheme {
            ImagePresetListDialog(
                presets, "first", { "OpenAI" }, { activated = it.id }, { edited = it.id },
                { renamed = it.id }, { deleted = it.id }, {}
            )
        } }
        compose.onNodeWithTag("image-preset-picker-row-first").assertIsDisplayed()
        compose.onNodeWithTag("image-preset-picker-menu-second").assertIsDisplayed().performClick()
        compose.onNodeWithText(localized(R.string.image_preset_rename)).performClick()
        assertEquals("second", renamed)
        assertNull(activated)
        compose.onNodeWithTag("image-preset-picker-menu-second").performClick()
        compose.onNodeWithText(localized(R.string.image_preset_delete)).performClick()
        assertEquals("second", deleted)
        compose.onNodeWithTag("image-preset-activate-second").performClick()
        assertEquals("second", activated)
        compose.onNodeWithTag("image-preset-edit-second").performClick()
        assertEquals("second", edited)
    }

    private fun localized(id: Int) = RuntimeEnvironment.getApplication().getString(id)
}
