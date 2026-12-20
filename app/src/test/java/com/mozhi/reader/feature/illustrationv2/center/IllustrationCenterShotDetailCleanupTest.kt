package com.mozhi.reader.feature.illustrationv2.center

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.mozhi.reader.feature.illustrationv2.IllustrationShotUi
import com.mozhi.reader.feature.illustrationv2.ReviewStatus
import com.mozhi.reader.feature.illustrationv2.ShotStatus
import com.mozhi.reader.ui.theme.MoReadTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 镜头详情去重与草稿态主操作可见性。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IllustrationCenterShotDetailCleanupTest {
    @get:Rule val compose = createComposeRule()

    private fun setDetail(shot: IllustrationShotUi, onEditPrompt: () -> Unit = {}, embedded: Boolean = false) {
        compose.setContent {
            MoReadTheme {
                Box(Modifier.fillMaxSize()) {
                    IllustrationCenterShotDetail(
                        shot = shot, busy = false, onBack = {}, onSelectVersion = {},
                        onCandidateSelected = { _, _ -> }, onAnalyze = {}, onRedraw = {}, onApprove = {},
                        onEditPrompt = onEditPrompt, onGenerate = {}, onAdopt = { _, _ -> },
                        onRetryUnknown = {}, onResolvePending = {}, embedded = embedded
                    )
                }
            }
        }
    }

    @Test fun shotDetailRendersOnlyOneStatusBadge() {
        setDetail(
            IllustrationShotUi(
                id = "shot-1", title = "镜头 1", anchorLabel = "原文位置 0–10",
                status = ShotStatus.NEEDS_REVIEW, review = ReviewStatus.MISSING
            )
        )
        compose.onAllNodesWithText("待审核").assertCountEquals(1)
    }

    @Test fun staleReviewDoesNotDuplicateAnalyzeButtonAlreadyInBottomBar() {
        setDetail(
            IllustrationShotUi(
                id = "shot-1", title = "镜头 1", anchorLabel = "原文位置 0–10",
                status = ShotStatus.NEEDS_REVIEW, review = ReviewStatus.STALE, canAnalyze = true
            )
        )
        compose.onNodeWithTag("center-shot-analyze").assertIsDisplayed()
        compose.onNodeWithTag("iv2-review-stale-analyze").assertDoesNotExist()
        compose.onNodeWithText("重新分析").assertDoesNotExist()
    }

    @Test fun draftPromptAlwaysExposesEditPromptButtonEvenOverBudget() {
        var edited = 0
        setDetail(
            IllustrationShotUi(
                id = "shot-1", title = "镜头 1", anchorLabel = "原文位置 0–10",
                status = ShotStatus.NEEDS_REVIEW, review = ReviewStatus.MISSING,
                promptDraft = true, canAnalyze = true, canEditPrompt = true
            ),
            onEditPrompt = { edited++ }
        )
        compose.onNodeWithTag("iv2-prompt-draft-hint").assertExists()
        compose.onNodeWithTag("center-shot-edit-prompt").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(1, edited)
    }

    @Test fun embeddedDetailRendersNormallyWithoutExtraStatusBarInset() {
        setDetail(
            IllustrationShotUi(
                id = "shot-1", title = "镜头 1", anchorLabel = "原文位置 0–10",
                status = ShotStatus.NEEDS_REVIEW, review = ReviewStatus.MISSING
            ),
            embedded = true
        )

        compose.onNodeWithTag("center-shot-detail-list").assertExists()
        compose.onNodeWithTag("center-shot-back").assertIsDisplayed().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("镜头 1").assertIsDisplayed()
    }
}