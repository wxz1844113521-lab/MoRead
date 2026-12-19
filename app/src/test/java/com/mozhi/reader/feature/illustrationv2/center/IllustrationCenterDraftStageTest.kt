package com.mozhi.reader.feature.illustrationv2.center

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.R
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.feature.illustrationv2.host.IllustrationHostState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w412dp-h1600dp-mdpi")
class IllustrationCenterDraftStageTest {
    @get:Rule val compose = createComposeRule()
    private val context: Application = ApplicationProvider.getApplicationContext()

    private fun passage(id: String) = SelectedPassage(id, 0, 0, 4, "正文片段", "anchor")

    private fun setDraftStage(
        state: IllustrationHostState,
        canAnalyze: Boolean = true,
        onAnalyze: () -> Unit = {},
        onDirectGenerate: () -> Unit = {},
        onChapter: () -> Unit = {},
        onOpenSection: (IllustrationCenterSection) -> Unit = {}
    ) {
        compose.setContent {
            MaterialTheme {
                Surface {
                    DraftStage(
                        state = state,
                        splitUi = emptyList(),
                        castSummary = "",
                        schemeSummary = "水彩 · nai-diffusion",
                        loreSummary = "1 条",
                        error = null,
                        notices = emptyList(),
                        blockers = emptyList(),
                        canAnalyze = canAnalyze,
                        onChapter = onChapter,
                        onEdit = {},
                        onRemove = {},
                        onMoveUp = {},
                        onOpenCast = {},
                        onOpenSection = onOpenSection,
                        onSelectSession = {},
                        onDeleteSession = {},
                        onAnalyze = onAnalyze,
                        onGoSplit = {},
                        onDirectGenerate = onDirectGenerate
                    )
                }
            }
        }
    }

    @Test fun singleDraftUsesAiSplitAsPrimaryAndSkipSplitAsSecondary() {
        var analyze = 0
        var direct = 0
        setDraftStage(
            state = IllustrationHostState(drafts = listOf(passage("p1"))),
            onAnalyze = { analyze++ },
            onDirectGenerate = { direct++ }
        )

        compose.onNodeWithTag("single-shot-ai-split").assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithText(context.getString(R.string.v133_center_create_primary_split)).assertIsDisplayed()
        compose.onNodeWithTag("single-shot-direct-generate").assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithText(context.getString(R.string.v133_center_create_skip_split)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.v133_center_create_skip_split_hint)).assertIsDisplayed()

        compose.onNodeWithTag("single-shot-ai-split").performClick()
        assertEquals(1, analyze)
        assertEquals(0, direct)
        compose.onNodeWithTag("single-shot-direct-generate").performClick()
        assertEquals(1, direct)
        // 清空收进标题行，不单独占一行。
        compose.onNodeWithTag("single-shot-clear").assertIsDisplayed()
    }

    @Test fun emptyDraftShowsGuidanceAndClickableChapterPlanAction() {
        var chapter = 0
        setDraftStage(
            state = IllustrationHostState(drafts = emptyList()),
            canAnalyze = false,
            onChapter = { chapter++ }
        )

        compose.onNodeWithTag("center-create-empty").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.v133_center_create_empty_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.v133_center_create_empty_body)).assertIsDisplayed()
        compose.onNodeWithTag("center-empty-chapter-plan").assertIsDisplayed().performClick()
        compose.onNodeWithTag("center-empty-start").assertIsDisplayed().performClick()
        assertEquals(2, chapter)
        compose.onNodeWithTag("single-shot-ai-split").assertDoesNotExist()
        compose.onNodeWithTag("iv2-analyze").assertDoesNotExist()
    }

    @Test fun unlockedCastHintOpensCharacterLockSection() {
        var opened: IllustrationCenterSection? = null
        setDraftStage(
            state = IllustrationHostState(drafts = listOf(passage("p1"))),
            onOpenSection = { opened = it }
        )

        compose.onNodeWithTag("center-cast-unlocked").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.v133_center_cast_unlocked)).assertIsDisplayed()
        compose.onNodeWithTag("center-cast-unlocked").performClick()
        assertEquals(IllustrationCenterSection.CHARACTERS, opened)
    }

    @Test fun pendingSuggestionsBannerRemainsActionable() {
        var opened: IllustrationCenterSection? = null
        setDraftStage(
            state = IllustrationHostState(drafts = listOf(passage("p1")), pendingSuggestions = 2),
            onOpenSection = { opened = it }
        )

        compose.onNodeWithTag("center-pending-suggestions-banner").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.iv2_pending_suggestions_action)).performClick()
        assertEquals(IllustrationCenterSection.CHARACTERS, opened)
    }
}