package com.mozhi.reader.ui.components

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.mozhi.reader.ui.theme.MoReadTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w393dp-h852dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MoReadWheelPickerSheetTest {
    @get:Rule val compose = createComposeRule()

    @Test fun shotLimitWheelIncludesAutoUnlimitedAndContinuousOneToTwenty() {
        var confirmed: Int? = null
        var optionsSize = 0
        compose.setContent {
            MoReadTheme {
                val options = shotLimitWheelOptions()
                optionsSize = options.size
                assertEquals(listOf(0, -1) + (1..20).toList(), options.map { it.value })
                MoReadWheelPickerContent(
                    title = "每章最大镜头数",
                    options = options,
                    selectedValue = 4,
                    onDismiss = {},
                    onConfirm = { confirmed = it }
                )
            }
        }
        assertEquals(22, optionsSize)
        compose.onNodeWithText("每章最大镜头数").assertIsDisplayed()
        compose.onNodeWithTag("wheel-picker-list").performScrollToNode(hasTestTag("wheel-picker-item-12"))
        compose.onNodeWithTag("wheel-picker-item-12").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("wheel-picker-confirm").performClick()
        compose.runOnIdle { assertEquals(12, confirmed) }
    }
}
