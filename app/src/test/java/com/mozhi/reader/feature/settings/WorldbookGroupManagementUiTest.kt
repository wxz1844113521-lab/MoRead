package com.mozhi.reader.feature.settings

import android.app.Application
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.lorebook.LoreWorldbook
import com.mozhi.reader.feature.illustrationv2.center.BookLoreSettingsContent
import com.mozhi.reader.feature.illustrationv2.center.StWorldbookImportDialog
import com.mozhi.reader.feature.illustrationv2.center.WorldbookImportPayload
import com.mozhi.reader.ui.theme.MoReadTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w412dp-h1600dp-mdpi")
class WorldbookGroupManagementUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun globalLoreGroupsWorldbooksSupportsCollapseAndBlueGreenQuickToggle() {
        val wb = LoreWorldbook(id = "wb-1", name = "仙侠服化道", scope = LoreScope.GLOBAL, enabled = true)
        val entries = listOf(
            LoreEntry(
                id = "e-blue",
                title = "水墨打底",
                scope = LoreScope.GLOBAL,
                worldbookId = "wb-1",
                isConstant = true,
                enabled = true,
                content = "清淡纸墨色调"
            ),
            LoreEntry(
                id = "e-green",
                title = "青云剑诀",
                scope = LoreScope.GLOBAL,
                worldbookId = "wb-1",
                isConstant = false,
                enabled = true,
                keys = listOf("长剑", "剑气"),
                content = "青色剑气缭绕"
            ),
            LoreEntry(
                id = "e-solo",
                title = "独立散条",
                scope = LoreScope.GLOBAL,
                worldbookId = null,
                isConstant = false,
                enabled = true,
                keys = listOf("雨夜"),
                content = "细雨与青石板"
            )
        )
        var toggledWorldbook: Pair<String, Boolean>? = null
        var toggledConstant: Pair<String, Boolean>? = null

        compose.setContent {
            MoReadTheme {
                Surface(Modifier.verticalScroll(rememberScrollState())) {
                    GlobalLoreSettingsPageContent(
                        entries = entries,
                        worldbooks = listOf(wb),
                        busy = false,
                        notice = null,
                        noticeIsError = false,
                        onSave = {},
                        onDelete = {},
                        onToggle = { _, _ -> },
                        onToggleConstant = { id, isConst -> toggledConstant = id to isConst },
                        onImport = {},
                        onToggleWorldbook = { id, on -> toggledWorldbook = id to on }
                    )
                }
            }
        }

        // Single worldbook starts expanded and can be collapsed/re-expanded cleanly.
        compose.onNodeWithTag("global-worldbook-header-wb-1").assertIsDisplayed()
        compose.onNodeWithTag("global-lore-row-e-blue").assertExists()
        compose.onNodeWithTag("global-lore-row-e-green").assertExists()
        compose.onNodeWithTag("global-lore-row-e-solo").assertExists()

        compose.onNodeWithTag("global-worldbook-header-wb-1").performClick()
        compose.onNodeWithTag("global-lore-row-e-blue").assertDoesNotExist()
        compose.onNodeWithTag("global-worldbook-header-wb-1").performClick()
        compose.onNodeWithTag("global-lore-row-e-blue").assertExists()

        // Worldbook master switch and per-entry blue/green light quick toggle work.
        compose.onNodeWithTag("global-worldbook-enabled-wb-1").performClick()
        assertEquals("wb-1" to false, toggledWorldbook)

        compose.onNodeWithTag("global-lore-light-e-green").performScrollTo().performClick()
        assertEquals("e-green" to true, toggledConstant)

        // Filter by blue (constant) hides green-light entries.
        compose.onNodeWithTag("global-lore-filter-constant").performScrollTo().performClick()
        compose.onNodeWithTag("global-lore-row-e-blue").assertExists()
        compose.onNodeWithTag("global-lore-row-e-green").assertDoesNotExist()
        compose.onNodeWithTag("global-lore-row-e-solo").assertDoesNotExist()
    }

    @Test fun wholeWorldbookImportDialogPreservesAllEntriesIncludingDisabledAndLongOnes() {
        val longContent = "长文设定".repeat(1200) // > 4,000 chars, must NOT be dropped
        val source = """
            {
              "name": "完整酒馆世界书",
              "entries": [
                {"uid": 1, "comment": "常驻条目", "constant": true, "disable": false, "content": "$longContent"},
                {"uid": 2, "comment": "原停用条目", "constant": false, "disable": true, "key": ["黑伞"], "content": "油纸伞"}
              ]
            }
        """.trimIndent()
        var importedPayload: WorldbookImportPayload? = null

        compose.setContent {
            MoReadTheme {
                Surface {
                    StWorldbookImportDialog(
                        source = source,
                        bookId = 7L,
                        busy = false,
                        lockedScope = LoreScope.BOOK,
                        onDismiss = {},
                        onImportWorldbook = { importedPayload = it }
                    )
                }
            }
        }

        compose.onNodeWithTag("worldbook-import-name").performScrollTo().performTextReplacement("自定义世界书名")
        compose.onNodeWithTag("worldbook-import-start-disabled").performScrollTo().performClick()
        compose.onNodeWithTag("st-import-confirm").performClick()

        val payload = checkNotNull(importedPayload)
        assertEquals("自定义世界书名", payload.name)
        assertEquals(LoreScope.BOOK, payload.scope)
        assertEquals(7L, payload.bookId)
        assertFalse(payload.enabled)
        assertEquals(2, payload.entries.size)
        assertTrue(payload.entries.single { it.title == "常驻条目" }.enabled)
        assertFalse(payload.entries.single { it.title == "原停用条目" }.enabled)
    }

    @Test fun bookLoreSheetShowsGroupedWorldbookAndCountsOnlyEffectiveEnabledEntries() {
        val wb = LoreWorldbook(
            id = "bwb-1",
            name = "本书专属世界书",
            scope = LoreScope.BOOK,
            bookId = 7L,
            enabled = false
        )
        val entries = listOf(
            LoreEntry(
                id = "e1",
                title = "暂随世界书停用",
                scope = LoreScope.BOOK,
                bookId = 7L,
                worldbookId = "bwb-1",
                enabled = true,
                content = "青衫"
            ),
            LoreEntry(
                id = "e2",
                title = "独立启用条目",
                scope = LoreScope.BOOK,
                bookId = 7L,
                worldbookId = null,
                enabled = true,
                isConstant = true,
                content = "月光"
            )
        )
        var toggledWb: Pair<String, Boolean>? = null

        compose.setContent {
            MoReadTheme {
                Surface {
                    BookLoreSettingsContent(
                        bookId = 7L,
                        entries = entries,
                        worldbooks = listOf(wb),
                        busy = false,
                        error = null,
                        onSave = {},
                        onDelete = {},
                        onToggle = { _, _ -> },
                        onDuplicate = {},
                        onImport = {},
                        onDismiss = {},
                        onToggleWorldbook = { id, on -> toggledWb = id to on }
                    )
                }
            }
        }

        compose.onNodeWithText("启用 1 / 共 2 条").assertIsDisplayed()
        compose.onNodeWithTag("book-worldbook-header-bwb-1").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("book-worldbook-enabled-bwb-1").performScrollTo().performClick()
        assertEquals("bwb-1" to true, toggledWb)
    }
}
