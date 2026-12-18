package com.mozhi.reader.feature.illustrationv2.center

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.runtime.Composable
import com.mozhi.reader.core.illustration.vision.StoryLookKind
import com.mozhi.reader.core.illustration.vision.StoryLookPatch
import com.mozhi.reader.core.illustration.vision.StoryLookTag
import com.mozhi.reader.ui.theme.MoReadTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CharacterStoryLookBarTest {
    @get:Rule val compose = createComposeRule()

    private fun render(content: @Composable () -> Unit) {
        compose.setContent { MoReadTheme { Box(Modifier.fillMaxSize()) { content() } } }
    }

    @Test fun summaryPrefersNoteThenAddedTagsThenDrops() {
        val withNote = StoryLookPatch(
            characterKey = "lin",
            add = listOf(StoryLookTag(en = "wet hair", zh = "湿发")),
            drop = listOf("ribbon"),
            note = "淋雨后披散着湿发"
        )
        assertEquals("淋雨后披散着湿发", storyLookSummary(withNote))
        assertEquals("湿发", storyLookSummary(withNote.copy(note = "")))
        assertEquals("wet hair", storyLookSummary(withNote.copy(note = "", add = listOf(StoryLookTag(en = "wet_hair")))))
        assertEquals("ribbon", storyLookSummary(withNote.copy(note = "", add = emptyList())))
        assertEquals("", storyLookSummary(null))
        assertTrue(withNote.hasVisibleStoryLook())
        assertFalse(StoryLookPatch("lin").hasVisibleStoryLook())
    }

    @Test fun badgeShowsCurrentStoryLookAndResetCallsBack() {
        var resets = 0
        val patch = StoryLookPatch(
            characterKey = "lin",
            add = listOf(StoryLookTag(en = "wet hair", zh = "湿发", kind = StoryLookKind.LOOK)),
            note = "淋雨后披散着湿发"
        )
        render {
            CharacterStoryLookBadge(characterKey = "lin", patch = patch, onReset = { resets++ })
        }
        compose.onNodeWithTag("character-story-look-lin").assertIsDisplayed()
        compose.onNodeWithText("现在：淋雨后披散着湿发").assertIsDisplayed()
        compose.onNodeWithTag("character-story-look-reset-lin").performClick()
        compose.runOnIdle { assertEquals(1, resets) }
    }

    @Test fun badgeIsHiddenWhenPatchEmptyOrMissing() {
        render {
            CharacterStoryLookBadge(characterKey = "lin", patch = null, onReset = {})
            CharacterStoryLookBadge(characterKey = "empty", patch = StoryLookPatch("empty"), onReset = {})
        }
        compose.onNodeWithTag("character-story-look-lin").assertDoesNotExist()
        compose.onNodeWithTag("character-story-look-empty").assertDoesNotExist()
    }

    @Test fun statusBarShowsSwitchUpdateAndClearAllWhenRecordsExist() {
        var toggled: Boolean? = null
        var updated = 0
        var cleared = 0
        render {
            CharacterStoryLookStatusBar(
                state = CharacterStoryLookUiState(
                    patches = mapOf("lin" to StoryLookPatch("lin", note = "湿发")),
                    autoEnabled = true,
                    loaded = true
                ),
                onToggleAuto = { toggled = it },
                onUpdateNow = { updated++ },
                onClearAll = { cleared++ }
            )
        }
        compose.onNodeWithText("按剧情记外貌").assertIsDisplayed()
        compose.onNodeWithTag("character-story-look-auto").assertIsOn().performClick()
        compose.runOnIdle { assertEquals(false, toggled) }
        compose.onNodeWithTag("character-story-look-update-now").performClick()
        compose.onNodeWithTag("character-story-look-clear-all").performClick()
        compose.runOnIdle {
            assertEquals(1, updated)
            assertEquals(1, cleared)
        }
    }

    @Test fun statusBarHidesClearAllWithoutRecordsAndDisablesWhileUpdating() {
        var toggled: Boolean? = null
        render {
            CharacterStoryLookStatusBar(
                state = CharacterStoryLookUiState(autoEnabled = false, updating = true, loaded = true),
                onToggleAuto = { toggled = it },
                onUpdateNow = {},
                onClearAll = {}
            )
        }
        compose.onNodeWithText("更新中…").assertIsDisplayed()
        compose.onNodeWithTag("character-story-look-auto").assertIsOff()
        compose.onNodeWithTag("character-story-look-clear-all").assertDoesNotExist()
        compose.onNodeWithTag("character-story-look-update-now").assertIsNotEnabled()
        compose.runOnIdle { assertEquals(null, toggled) }
    }
}