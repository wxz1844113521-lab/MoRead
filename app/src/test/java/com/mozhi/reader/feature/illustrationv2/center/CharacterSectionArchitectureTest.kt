package com.mozhi.reader.feature.illustrationv2.center

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.core.characteranalysis.CharacterSuggestion
import com.mozhi.reader.core.characteranalysis.SuggestionFields
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.ui.theme.MoReadTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CharacterSectionArchitectureTest {
    @get:Rule val compose = createComposeRule()

    private fun render(content: @Composable () -> Unit) {
        compose.setContent { MoReadTheme { Box(Modifier.fillMaxSize()) { content() } } }
    }

    private fun suggestion(
        id: String,
        characterKey: String? = null,
        name: String = "慕雪仪",
        field: String = SuggestionFields.APPEARANCE,
        start: Int = 3,
        end: Int = 3
    ) = CharacterSuggestion(
        id = id,
        bookId = 7L,
        characterKey = characterKey,
        name = name,
        field = field,
        oldValue = "",
        newValue = "白衣胜雪，眉目清冷",
        sourceChapterStart = start,
        sourceChapterEnd = end
    )

    private fun character(
        key: String,
        name: String,
        appearance: String = "",
        locked: Boolean = false,
        confirmed: Boolean = false
    ) = NovelWorkbenchCharacterEntity(
        bookId = 7L,
        characterKey = key,
        name = name,
        appearance = appearance,
        appearanceLocked = locked,
        confirmed = confirmed,
        updatedAt = 0L
    )

    @Test fun suggestionCardFormatsSingleChapterAndShowsMergedDuplicates() {
        var accepted = 0
        var rejected = 0
        val group = groupCharacterSuggestions(listOf(suggestion("a"), suggestion("b"))).single()
        render {
            SuggestionCard(group = group, busy = false, onReject = { rejected++ }, onAccept = { accepted++ })
        }
        compose.onNodeWithTag("nai-suggestion-source-a").assertTextEquals("来源：第 4 章")
        compose.onNodeWithText("来源：第 4–4 章", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("nai-suggestion-duplicates-a").assertTextEquals("已合并 2 条重复")
        compose.onNodeWithTag("nai-suggestion-accept-a").assertIsDisplayed().performClick()
        compose.onNodeWithTag("nai-suggestion-reject-a").performClick()
        compose.runOnIdle {
            assertEquals(1, accepted)
            assertEquals(1, rejected)
        }
    }

    @Test fun acceptAllAlwaysOpensConfirmationWithImpactCounts() {
        var acceptAllCalls = 0
        val characters = listOf(
            character("k1", "慕雪仪", appearance = "白衣胜雪", locked = true, confirmed = true),
            character("k2", "沈砚", appearance = "")
        )
        render {
            Column {
                CharacterSuggestionInbox(
                    suggestions = listOf(
                        suggestion("s1", characterKey = "k1", name = "慕雪仪"),
                        suggestion("s2", characterKey = null, name = "沈砚", field = SuggestionFields.DESCRIPTION, start = 4, end = 4)
                    ),
                    characters = characters,
                    busy = false,
                    onRejectAll = {},
                    onAcceptAll = { acceptAllCalls++ },
                    onReject = {},
                    onAccept = {}
                )
            }
        }
        compose.onNodeWithTag("nai-suggestions-accept-all").assertIsDisplayed().performClick()
        compose.onNodeWithText("确认全部通过？").assertIsDisplayed()
        compose.onNodeWithText("将接受并锁定 2 条建议，其中 1 位角色已存在固定外貌。").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, acceptAllCalls) }

        compose.onNodeWithTag("nai-suggestions-accept-all-cancel").performClick()
        compose.onNodeWithText("确认全部通过？").assertDoesNotExist()

        compose.onNodeWithTag("nai-suggestions-accept-all").performClick()
        compose.onNodeWithTag("nai-suggestions-accept-all-confirm").performClick()
        compose.runOnIdle { assertEquals(1, acceptAllCalls) }
    }

    @Test fun acceptAllWithSingleSuggestionStillRequiresConfirmation() {
        var acceptAllCalls = 0
        render {
            Column {
                CharacterSuggestionInbox(
                    suggestions = listOf(suggestion("only", name = "新角色")),
                    characters = emptyList(),
                    busy = false,
                    onRejectAll = {},
                    onAcceptAll = { acceptAllCalls++ },
                    onReject = {},
                    onAccept = {}
                )
            }
        }
        compose.onNodeWithTag("nai-suggestions-accept-all").performClick()
        compose.onNodeWithText("确认全部通过？").assertIsDisplayed()
        compose.onNodeWithText("将接受并锁定 1 条建议，其中 0 位角色已存在固定外貌。").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, acceptAllCalls) }
        compose.onNodeWithTag("nai-suggestions-accept-all-confirm").performClick()
        compose.runOnIdle { assertEquals(1, acceptAllCalls) }
    }

    @Test fun characterCardLockButtonReflectsStateAndDropsLegacyBadge() {
        var toggles = 0
        render {
            Column {
                CharacterCard(
                    character = character(
                        key = "lin",
                        name = "林晚",
                        appearance = "墨发雪肤，左眼下有泪痣。silver hair, red eyes"
                    ),
                    looks = emptyList(),
                    busy = false,
                    onEdit = {},
                    onAddLook = {},
                    onDelete = {},
                    onToggleLock = { toggles++ },
                    onEditLook = {},
                    onDeleteLook = {}
                )
                CharacterCard(
                    character = character(
                        key = "mu",
                        name = "慕雪仪",
                        appearance = "白衣胜雪",
                        locked = true,
                        confirmed = true
                    ),
                    looks = emptyList(),
                    busy = false,
                    onEdit = {},
                    onAddLook = {},
                    onDelete = {},
                    onToggleLock = {},
                    onEditLook = {},
                    onDeleteLook = {}
                )
            }
        }
        compose.onNodeWithTag("center-character-lock-lin").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, toggles) }
        compose.onNodeWithText("锁定").assertIsDisplayed()
        compose.onNodeWithTag("center-character-lock-mu").assertIsDisplayed()
        compose.onNodeWithText("已锁定").assertIsDisplayed()
        compose.onNodeWithText("尚未锁定，不会送入生图").assertDoesNotExist()
        compose.onNodeWithTag("center-character-menu-lin").assertIsDisplayed()
        compose.onNodeWithTag("character-appearance-lin", useUnmergedTree = true)
            .assertTextEquals("墨发雪肤，左眼下有泪痣。")
        compose.onNodeWithTag("character-appearance-tags-lin", useUnmergedTree = true)
            .assertTextEquals("silver hair, red eyes")
    }

    @Test fun characterLookTimelineCollapsesToSingleLineWithOverflowMenu() {
        var edited: String? = null
        var deleted: String? = null
        val look = LookSpec(
            id = "look-1",
            characterKey = "lin",
            name = "林晚",
            sinceChapter = 1,
            natural = "湿发裹着披风"
        )
        render {
            CharacterCard(
                character = character(key = "lin", name = "林晚", appearance = "墨发雪肤"),
                looks = listOf(look),
                busy = false,
                onEdit = {},
                onAddLook = {},
                onDelete = {},
                onToggleLock = {},
                onEditLook = { edited = it.id },
                onDeleteLook = { deleted = it }
            )
        }
        compose.onNodeWithTag("character-look-summary-look-1", useUnmergedTree = true)
            .assertTextEquals("第 2 章起 · 湿发裹着披风")
        compose.onNodeWithTag("character-look-menu-look-1").performClick()
        compose.onNodeWithTag("character-look-edit-look-1").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("look-1", edited) }
        compose.onNodeWithTag("character-look-menu-look-1").performClick()
        compose.onNodeWithTag("character-look-delete-look-1").performClick()
        compose.runOnIdle { assertEquals("look-1", deleted) }
    }
}