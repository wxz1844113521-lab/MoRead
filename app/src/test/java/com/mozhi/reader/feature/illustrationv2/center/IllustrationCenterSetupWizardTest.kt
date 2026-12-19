package com.mozhi.reader.feature.illustrationv2.center

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationDensity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w412dp-h1600dp-mdpi")
class IllustrationCenterSetupWizardTest {
    @get:Rule val compose = createComposeRule()

    private val context: Application = ApplicationProvider.getApplicationContext()

    private fun state(followModel: Boolean = true, activePreset: String? = "p1") = IllustrationCenterState(
        ready = true,
        bookId = 1L,
        chapterIndex = 2,
        bookTitle = "山河故人",
        chapterTitle = "第三章",
        visionSetupDone = false,
        automationPolicy = IllustrationAutomationPolicy(
            mode = IllustrationAutomationMode.MANUAL,
            density = IllustrationDensity.ADAPTIVE,
            preGenerateChapters = 1
        ),
        directorPresets = listOf(
            "p1" to "Tag 词组风格",
            "p2" to "自然语言长句风格",
            "p3" to "电影大师文生图导演 · 精简版"
        ),
        activeDirectorPresetId = activePreset,
        directorFollowModel = followModel,
        loreActiveCount = 2,
        lockedCharacterCount = 1
    )

    private fun setWizard(
        followModel: Boolean = true,
        onConfirm: (IllustrationAutomationPolicy, String?, Boolean) -> Unit = { _, _, _ -> },
        onDismiss: () -> Unit = {},
        onOpenSection: (IllustrationCenterSection) -> Unit = {}
    ) {
        val center = state(followModel = followModel)
        compose.setContent {
            MaterialTheme {
                Surface {
                    IllustrationCenterSetupWizard(
                        state = center,
                        onConfirm = onConfirm,
                        onDismiss = onDismiss,
                        onOpenSection = onOpenSection
                    )
                }
            }
        }
    }

    @Test fun promptPresetsRenderAsSingleChoiceRowsWithRecommendationAndForwardSelection() {
        var confirmedPolicy: IllustrationAutomationPolicy? = null
        var confirmedPreset: String? = "unset"
        var confirmedFollow = false
        setWizard(onConfirm = { policy, preset, follow ->
            confirmedPolicy = policy
            confirmedPreset = preset
            confirmedFollow = follow
        })

        compose.onNodeWithTag("vision-wizard-preset-follow").assertIsSelected()
        compose.onNodeWithTag("vision-wizard-preset-p1").assertIsNotSelected()
        compose.onNodeWithText(context.getString(R.string.v133_wizard_recommended)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.v133_wizard_preset_follow_desc)).assertIsDisplayed()

        compose.onNodeWithTag("vision-wizard-preset-p2").performScrollTo().performClick()
        compose.onNodeWithTag("vision-wizard-preset-p2").assertIsSelected()
        compose.onNodeWithTag("vision-wizard-preset-follow").assertIsNotSelected()
        compose.onAllNodesWithText(context.getString(R.string.v133_wizard_preset_option_desc))
            .assertCountEquals(3)

        compose.onNodeWithTag("vision-wizard-confirm").performClick()
        assertEquals("p2", confirmedPreset)
        assertFalse(confirmedFollow)
        assertEquals(IllustrationAutomationMode.MANUAL, confirmedPolicy?.mode)
    }

    @Test fun styleSummaryKeepsUserInWizardAndLoreEntrySitsInFirstStep() {
        var dismissed = 0
        var opened: IllustrationCenterSection? = null
        setWizard(onDismiss = { dismissed++ }, onOpenSection = { opened = it })

        compose.onNodeWithTag("vision-wizard-step-1").assertIsDisplayed()
        compose.onNodeWithTag("vision-wizard-style-summary").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.v133_wizard_style_active_summary))
            .assertIsDisplayed()
        compose.onNodeWithTag("vision-wizard-open-settings").performScrollTo().performClick()
        assertEquals(IllustrationCenterSection.SETTINGS, opened)
        assertEquals("调整画风不应关闭向导", 0, dismissed)

        compose.onNodeWithTag("vision-wizard-lore-row").assertIsDisplayed()
        compose.onNodeWithTag("vision-wizard-lore-action").performScrollTo().performClick()
        assertEquals(IllustrationCenterSection.LORE, opened)
        assertEquals(1, dismissed)
    }

    @Test fun threeStepsDividerAndBottomPaddingArePresent() {
        setWizard()

        compose.onNodeWithTag("vision-wizard-step-1").assertIsDisplayed()
        compose.onNodeWithTag("vision-wizard-step-2").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("vision-wizard-step-3").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("vision-wizard-bottom-divider").assertIsDisplayed()
        compose.onNodeWithTag("vision-wizard-confirm").assertIsDisplayed()
        compose.onNodeWithTag("vision-wizard-later").assertIsDisplayed()
        val confirmBounds = compose.onNodeWithTag("vision-wizard-confirm").fetchSemanticsNode().boundsInRoot
        val wizardBounds = compose.onNodeWithTag("vision-setup-wizard").fetchSemanticsNode().boundsInRoot
        assertTrue("底部按钮不应被弹窗裁切", confirmBounds.bottom <= wizardBounds.bottom + 1f)
    }
}