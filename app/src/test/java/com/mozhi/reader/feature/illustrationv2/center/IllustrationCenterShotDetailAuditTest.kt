package com.mozhi.reader.feature.illustrationv2.center

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import com.mozhi.reader.ai.illustrationv2.FrozenLoreHit
import com.mozhi.reader.ai.illustrationv2.FrozenPromptSource
import com.mozhi.reader.ai.illustrationv2.PromptSourceField
import com.mozhi.reader.ai.illustrationv2.PromptSourceKind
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IllustrationCenterShotDetailAuditTest {
    @get:Rule val compose = createComposeRule()

    private fun shot(
        promptSources: List<FrozenPromptSource> = listOf(
            FrozenPromptSource("st:scene", PromptSourceKind.DIRECTOR_PRESET,
                "ST 导演：合成多图预设·场景", PromptSourceField.POSITIVE, listOf("1girl", "moonlight"))
        ),
        loreHits: List<FrozenLoreHit> = listOf(
            FrozenLoreHit("blue-1", "常驻画风", true, contentPreview = "silver hair, blue eyes"),
            FrozenLoreHit("green-1", "雨夜触发", false, listOf("回头"), contentPreview = "rainy night, streetlight")
        )
    ) = IllustrationShotUi(
        id = "shot-1", title = "镜头 1", anchorLabel = "原文位置 0–10",
        description = "月光下的少年回头。", status = ShotStatus.NEEDS_REVIEW, review = ReviewStatus.MISSING,
        promptSources = promptSources, directorPresetName = "合成多图预设", loreHits = loreHits
    )

    private fun setDetail(shot: IllustrationShotUi) {
        compose.setContent {
            MoReadTheme {
                Box(Modifier.fillMaxSize()) {
                    IllustrationCenterShotDetail(
                        shot = shot, busy = false, onBack = {}, onSelectVersion = {},
                        onCandidateSelected = { _, _ -> }, onAnalyze = {}, onRedraw = {}, onApprove = {},
                        onEditPrompt = {}, onGenerate = {}, onAdopt = { _, _ -> },
                        onRetryUnknown = {}, onResolvePending = {}
                    )
                }
            }
        }
    }

    @Test
    fun shotDetailShowsEffectivePresetAndBlueGreenLoreHitsWithoutTapping() {
        setDetail(shot())
        compose.onNodeWithTag("center-shot-detail-list")
            .performScrollToNode(hasTestTag("center-prompt-effective-preset"))
        compose.onNodeWithText("生效预设：合成多图预设").assertIsDisplayed()
        compose.onNodeWithTag("center-shot-detail-list")
            .performScrollToNode(hasText("常驻画风"))
        compose.onNodeWithText("常驻生效设定").assertIsDisplayed()
        compose.onNodeWithText("常驻画风").assertIsDisplayed()
        compose.onNodeWithTag("center-shot-detail-list")
            .performScrollToNode(hasText("雨夜触发"))
        compose.onNodeWithText("关键词触发设定").assertIsDisplayed()
        compose.onNodeWithText("雨夜触发").assertIsDisplayed()
        compose.onNodeWithTag("center-shot-detail-list")
            .performScrollToNode(hasText("命中：回头"))
        compose.onNodeWithText("视觉设定命中（常驻 1 · 触发 1）").assertExists()
    }

    @Test
    fun shotDetailShowsLoreAuditEvenWhenPromptSourcesAreEmpty() {
        setDetail(shot(promptSources = emptyList()))
        compose.onNodeWithTag("center-shot-detail-list")
            .performScrollToNode(hasTestTag("center-prompt-effective-preset"))
        compose.onNodeWithText("生效预设：合成多图预设").assertIsDisplayed()
        compose.onNodeWithTag("center-shot-detail-list")
            .performScrollToNode(hasText("雨夜触发"))
        compose.onNodeWithText("雨夜触发").assertIsDisplayed()
    }

    @Test
    fun promptSourceCountDoesNotDoubleCountLoreHitsAlreadyInPromptSources() {
        val sources = listOf(
            FrozenPromptSource("st:scene", PromptSourceKind.DIRECTOR_PRESET,
                "ST 导演：合成多图预设·场景", PromptSourceField.POSITIVE, listOf("1girl", "moonlight")),
            FrozenPromptSource("lore:blue-1", PromptSourceKind.LORE_CONSTANT, "常驻画风",
                PromptSourceField.POSITIVE, listOf("silver hair", "blue eyes")),
            FrozenPromptSource("lore:green-1", PromptSourceKind.LORE_TRIGGERED, "雨夜触发",
                PromptSourceField.POSITIVE, listOf("rainy night", "streetlight"))
        )
        val hits = listOf(
            FrozenLoreHit("blue-1", "常驻画风", true, contentPreview = "silver hair, blue eyes"),
            FrozenLoreHit("green-1", "雨夜触发", false, listOf("回头"), contentPreview = "rainy night, streetlight")
        )
        assertEquals(3, promptSourceTotalCount(sources, hits))
        assertEquals(2, promptSourceTotalCount(sources.take(1), hits.take(1)))
        setDetail(shot(promptSources = sources, loreHits = hits))
        compose.onNodeWithTag("center-shot-detail-list")
            .performScrollToNode(hasTestTag("shot-prompt-sources"))
        compose.onNodeWithText("共 3 条 · 导演预设 / 世界书 / 角色快照 / 质量前缀").assertExists()
        compose.onNodeWithText("视觉设定命中（常驻 1 · 触发 1）").assertExists()
    }
}