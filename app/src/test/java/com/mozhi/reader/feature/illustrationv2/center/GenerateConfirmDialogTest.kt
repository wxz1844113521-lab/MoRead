package com.mozhi.reader.feature.illustrationv2.center

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.R
import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.illustrationv2.FrozenLoreHit
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.feature.illustrationv2.IllustrationShotUi
import com.mozhi.reader.feature.illustrationv2.IllustrationVersionUi
import com.mozhi.reader.feature.illustrationv2.ReviewStatus
import com.mozhi.reader.feature.illustrationv2.ShotStatus
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmContext
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmCoordinator
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmPolishRequest
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmPolishResult
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmPolisher
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmPreferences
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmPromptSaver
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmTarget
import com.mozhi.reader.ui.theme.MoReadTheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w412dp-h915dp-xhdpi")
class GenerateConfirmDialogTest {
    @get:Rule val compose = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private val presets = listOf(
        DirectorPreset("tag-preset", "Tag 词组风格", targetModelType = DirectorModelType.TAG,
            systemPrompt = "tag director"),
        DirectorPreset("natural-preset", "自然语言长句风格",
            targetModelType = DirectorModelType.NATURAL_LANGUAGE, systemPrompt = "natural director")
    )
    private val lore = listOf(
        LoreEntry("const-1", "常驻画风", isConstant = true, content = "silver hair"),
        LoreEntry("trig-1", "雨夜触发", keys = listOf("雨"), content = "rainy night"),
        LoreEntry("extra-1", "备用设定", keys = listOf("剑"), content = "glowing sword")
    )
    private val target = GenerateConfirmTarget(
        shotId = "shot-1",
        title = "镜头 1",
        positive = "masterpiece, walking in rain",
        negative = "lowres",
        loreHits = listOf(
            FrozenLoreHit("const-1", "常驻画风", true, contentPreview = "silver hair"),
            FrozenLoreHit("trig-1", "雨夜触发", false, listOf("雨"), contentPreview = "rainy night")
        ),
        presetId = "tag-preset",
        presetName = "Tag 词组风格"
    )

    private class FakePolisher(
        private val reply: (GenerateConfirmPolishRequest) -> GenerateConfirmPolishResult
    ) : GenerateConfirmPolisher {
        val requests = mutableListOf<GenerateConfirmPolishRequest>()
        var failure: Exception? = null
        override suspend fun polish(request: GenerateConfirmPolishRequest): GenerateConfirmPolishResult {
            requests += request
            failure?.let { throw it }
            return reply(request)
        }
    }

    private class RecordingSaver : GenerateConfirmPromptSaver {
        val saved = mutableListOf<Triple<String, String, String>>()
        override suspend fun save(shotId: String, positive: String, negative: String) {
            saved += Triple(shotId, positive, negative)
        }
    }

    private fun coordinator(
        polisher: GenerateConfirmPolisher = FakePolisher { GenerateConfirmPolishResult("polished positive", "polished negative") },
        saver: GenerateConfirmPromptSaver = RecordingSaver(),
        generated: MutableList<List<String>> = mutableListOf()
    ) = GenerateConfirmCoordinator(
        targets = listOf(target),
        presets = presets,
        availableLore = lore,
        context = GenerateConfirmContext(schemeId = "scheme",
            selectionByShot = mapOf("shot-1" to "她回头"), windowByShot = mapOf("shot-1" to "雨停了")),
        polisher = polisher,
        promptSaver = saver,
        generator = { ids -> generated += ids },
        expectedImages = 1
    )

    private fun setDialog(
        coordinator: GenerateConfirmCoordinator,
        onDismiss: () -> Unit = {},
        onSkipChange: (Boolean) -> Unit = {}
    ) {
        compose.setContent {
            MoReadTheme {
                var skip by remember { mutableStateOf(false) }
                GenerateConfirmDialog(
                    coordinator = coordinator,
                    skipGenerateConfirm = skip,
                    onSkipGenerateConfirmChange = { skip = it; onSkipChange(it) },
                    onDismiss = onDismiss
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun presetSwitchShowsDirtyHintBlocksSubmitAndRepolishRefreshesPreview() {
        val polisher = FakePolisher { request ->
            GenerateConfirmPolishResult("${request.preset.id} positive", "${request.preset.id} negative")
        }
        val coordinator = coordinator(polisher)
        setDialog(coordinator)

        compose.onNodeWithTag("generate-confirm-dialog").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.generate_confirm_title)).assertIsDisplayed()
        compose.onNodeWithTag("generate-confirm-chip-const-1").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("generate-confirm-chip-trig-1").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("generate-confirm-chip-extra-1").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("generate-confirm-submit").assertIsEnabled()
        compose.onNodeWithTag("generate-confirm-dirty-hint").assertDoesNotExist()

        compose.onNodeWithTag("generate-confirm-preset-natural-preset").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("generate-confirm-dirty-hint").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("generate-confirm-submit").assertIsNotEnabled()

        compose.onNodeWithTag("generate-confirm-repolish").performClick()
        compose.waitUntil(5_000) { polisher.requests.size == 1 && !coordinator.state.value.polishing }
        compose.waitForIdle()

        assertEquals("natural-preset", polisher.requests.single().preset.id)
        compose.onNodeWithTag("generate-confirm-dirty-hint").assertDoesNotExist()
        compose.onNodeWithTag("generate-confirm-repolished-hint").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("generate-confirm-submit").assertIsEnabled()
        compose.onNodeWithTag("generate-confirm-positive").performScrollTo()
            .assertTextContains("natural-preset positive")
        compose.onNodeWithTag("generate-confirm-negative").performScrollTo()
            .assertTextContains("natural-preset negative")
    }

    @Test
    fun chipRemoveManualAddRepolishEditAndConfirmReachGatewayInOrder() {
        val polisher = FakePolisher { GenerateConfirmPolishResult("polished positive", "polished negative") }
        val saver = RecordingSaver()
        val generated = mutableListOf<List<String>>()
        var dismissed = false
        val coordinator = coordinator(polisher, saver, generated)
        setDialog(coordinator, onDismiss = { dismissed = true })

        compose.onNodeWithTag("generate-confirm-chip-trig-1").performScrollTo().performClick()
        compose.onNodeWithTag("generate-confirm-chip-extra-1").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("generate-confirm-dirty-hint").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("generate-confirm-submit").assertIsNotEnabled()

        compose.onNodeWithTag("generate-confirm-repolish").performClick()
        compose.waitUntil(5_000) { polisher.requests.size == 1 && !coordinator.state.value.polishing }
        compose.waitForIdle()
        val request = polisher.requests.single()
        assertEquals(listOf("const-1"), request.constant.map { it.id })
        assertEquals(listOf("extra-1"), request.triggered.map { it.id })

        compose.onNodeWithTag("generate-confirm-positive").performScrollTo()
            .performTextReplacement("manual positive")
        compose.waitForIdle()
        compose.onNodeWithTag("generate-confirm-prompt-changed").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("generate-confirm-submit").performClick()
        compose.waitUntil(5_000) { dismissed && generated.isNotEmpty() }
        compose.waitForIdle()

        assertEquals(listOf(Triple("shot-1", "manual positive", "polished negative")), saver.saved)
        assertEquals(listOf(listOf("shot-1")), generated)
    }

    @Test
    fun polishErrorIsShownAndSkipCheckboxWritesPreference() {
        val polisher = FakePolisher { GenerateConfirmPolishResult("x", "y") }
        polisher.failure = IllegalStateException("model offline")
        val coordinator = coordinator(polisher)
        val skipCalls = mutableListOf<Boolean>()
        setDialog(coordinator, onSkipChange = { skipCalls += it })

        compose.onNodeWithTag("generate-confirm-skip-next").performClick()
        compose.waitForIdle()
        assertEquals(listOf(true), skipCalls)

        compose.onNodeWithTag("generate-confirm-chip-trig-1").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("generate-confirm-repolish").performClick()
        compose.waitUntil(5_000) { polisher.requests.size == 1 && coordinator.state.value.error != null }
        compose.waitForIdle()
        compose.onNodeWithTag("generate-confirm-error").assertExists()
        compose.onNodeWithText("model offline").assertExists()
        compose.onNodeWithTag("generate-confirm-submit").assertIsNotEnabled()
    }

    @Test
    fun skipGenerateConfirmPreferenceDefaultsFalseAndPersistsTrue() {
        val prefs = GenerateConfirmPreferences(context)
        prefs.skipGenerateConfirm = false
        assertFalse(GenerateConfirmPreferences(context).skipGenerateConfirm)
        prefs.skipGenerateConfirm = true
        assertTrue(GenerateConfirmPreferences(context).skipGenerateConfirm)
        prefs.skipGenerateConfirm = false
    }

    @Test
    fun shotDetailKeepsAtMostTwoPrimaryButtonsPerRow() {
        val shot = IllustrationShotUi(
            id = "shot-1",
            title = "镜头 1",
            anchorLabel = "原文位置 0–10",
            status = ShotStatus.NOT_STARTED,
            review = ReviewStatus.CURRENT,
            versions = listOf(IllustrationVersionUi("v1", "候选 1", "/tmp/a.png",
                assetAvailable = true, adopted = false)),
            selectedVersionId = "v1",
            generationAllowed = true,
            adoptionAllowed = true,
            canReview = true,
            canAnalyze = true
        )
        compose.setContent {
            MoReadTheme {
                IllustrationCenterShotDetail(
                    shot = shot, busy = false, onBack = {}, onSelectVersion = {},
                    onCandidateSelected = { _, _ -> }, onAnalyze = {}, onRedraw = {},
                    onApprove = {}, onEditPrompt = {}, onGenerate = {}, onAdopt = { _, _ -> },
                    onRetryUnknown = {}, onResolvePending = {}
                )
            }
        }
        compose.waitForIdle()

        val generate = compose.onNodeWithTag("iv2-generate").fetchSemanticsNode().boundsInRoot
        val adopt = compose.onNodeWithTag("iv2-adopt").fetchSemanticsNode().boundsInRoot
        val review = compose.onNodeWithTag("iv2-review").fetchSemanticsNode().boundsInRoot
        val analyze = compose.onNodeWithTag("center-shot-analyze").fetchSemanticsNode().boundsInRoot
        assertTrue(abs(generate.top - adopt.top) < 2f)
        assertTrue(review.top > generate.bottom)
        assertTrue(abs(review.top - analyze.top) < 2f)
    }
}