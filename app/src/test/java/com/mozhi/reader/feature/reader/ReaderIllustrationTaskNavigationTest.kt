package com.mozhi.reader.feature.reader

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationPolicyCard
import com.mozhi.reader.ui.theme.MoReadTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReaderIllustrationTaskNavigationTest {
    @get:Rule val compose = createComposeRule()

    private fun render(content: @Composable () -> Unit) {
        compose.setContent {
            MoReadTheme {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { content() }
            }
        }
    }

    @Test
    fun taskButtonNamesItsCreationDestinationAndKeepsNavigationCallback() {
        var opensCreation = 0
        render {
            IllustrationAutomationPolicyCard(
                policy = IllustrationAutomationPolicy(),
                onPolicyChange = {},
                onOpenTasks = { opensCreation++ }
            )
        }

        compose.onNodeWithTag("automation-task-open-center")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextEquals("打开配图创作")
            .performClick()

        compose.runOnIdle { assertEquals(1, opensCreation) }
    }
}
