package com.mozhi.reader.feature.illustrationv2.center

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.StylePresetStore
import com.mozhi.reader.core.illustration.vision.composeStylePrompt
import com.mozhi.reader.ui.theme.MoReadTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CharacterLorePolishTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val temporary = TemporaryFolder()

    private fun render(content: @Composable () -> Unit) {
        compose.setContent { MoReadTheme { Box(Modifier.fillMaxSize()) { content() } } }
    }

    private fun heightDp(node: SemanticsNodeInteraction): Float {
        val bounds = node.getUnclippedBoundsInRoot()
        return (bounds.bottom - bounds.top).value
    }

    @Test fun stylePresetSectionPrefersNoteAndKeepsPromptPreviewSingleLine() {
        val store = StylePresetStore(File(temporary.root, "style-presets-v1.json"))
        store.savePreset(
            StylePreset(
                id = "custom-note",
                name = "雨夜水墨",
                note = "适合雨夜场景，水墨氤氲",
                artistTags = "rainy night, ink wash, moody lighting, lots of extra tags"
            )
        )
        render {
            StylePresetSection(bookId = 7L, store = store, enabled = true, onStyleChanged = {})
        }
        compose.waitForIdle()
        val note = compose.onNodeWithTag("style-preset-prompt-custom-note", useUnmergedTree = true)
        note.assertTextEquals("适合雨夜场景，水墨氤氲")
        val noteHeight = heightDp(note)
        assertTrue("note preview should stay single line, height=$noteHeight", noteHeight in 1f..30f)

        val builtin = compose.onNodeWithTag("style-preset-prompt-builtin-ink-xianxia", useUnmergedTree = true)
        builtin.assertIsDisplayed()
        val builtinHeight = heightDp(builtin)
        assertTrue("English prompt should stay single line, height=$builtinHeight", builtinHeight in 1f..30f)

        compose.onNodeWithTag("style-preset-new").assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithText("新建画风").assertIsDisplayed()

        val custom = store.presets().first { it.id == "custom-note" }
        val ink = store.presets().first { it.id == "builtin-ink-xianxia" }
        assertEquals("适合雨夜场景，水墨氤氲", stylePresetPromptPreview(custom))
        assertEquals(composeStylePrompt(ink), stylePresetPromptPreview(ink))
    }

    @Test fun directorPresetSummaryAndCurrentLineAllowTwoLines() {
        val longName = "超长名称的单图导演预设用于验证窄屏整章多图模板摘要不会被截成一行省略号"
        render {
            Column(Modifier.width(190.dp)) {
                DirectorPresetFoldSection(
                    title = "导演预设",
                    summary = "单图：$longName（跟随模型） · 整章：超长整章多图模板名称",
                    initiallyExpanded = false,
                    testTag = "center-lore-rules-section"
                ) {}
                DirectorPresetCard(
                    directorName = longName,
                    presets = emptyList(),
                    activePresetId = null,
                    followModelType = true,
                    busy = false,
                    onFollowModel = {},
                    onSelectPreset = {},
                    onEditPreset = {},
                    onDuplicatePreset = {},
                    onDeletePreset = {}
                )
            }
        }
        val summaryHeight = heightDp(compose.onNodeWithTag("director-preset-summary", useUnmergedTree = true))
        val currentHeight = heightDp(compose.onNodeWithTag("director-preset-current", useUnmergedTree = true))
        assertTrue("summary should wrap up to 2 lines, height=$summaryHeight", summaryHeight in 24f..48f)
        assertTrue("current line should wrap up to 2 lines, height=$currentHeight", currentHeight in 24f..48f)

        compose.onNodeWithTag("center-lore-rules-section").performClick()
        compose.onNodeWithTag("director-preset-current").assertIsDisplayed()
    }
}