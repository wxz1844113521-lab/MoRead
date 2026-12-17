package com.mozhi.reader.feature.illustrationv2

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.mozhi.reader.ui.theme.MoReadTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FoldSectionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun expandSignalOpensControlledFoldSectionWithoutUserClick() {
        val signal = mutableStateOf(0)
        compose.setContent {
            MoReadTheme {
                Column(Modifier.fillMaxSize()) {
                    FoldSection(title = "角色自动分析", expandSignal = signal.value,
                        testTag = "fold-section-header") {
                        Text("待确认建议", modifier = Modifier.testTag("fold-section-content"))
                    }
                }
            }
        }
        compose.onNodeWithTag("fold-section-content").assertDoesNotExist()
        compose.runOnIdle { signal.value = 1 }
        compose.waitForIdle()
        compose.onNodeWithTag("fold-section-content").assertIsDisplayed()
        compose.onNodeWithTag("fold-section-header").performClick()
        compose.onNodeWithTag("fold-section-content").assertDoesNotExist()
    }
}
