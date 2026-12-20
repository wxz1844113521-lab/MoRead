package com.mozhi.reader.feature.illustrationv2.center

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.R
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.feature.reader.ReaderIllustrationPassage
import com.mozhi.reader.feature.reader.ReaderIllustrationRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN")
class BookLoreSettingsSheetTest {
    @get:Rule val compose = createComposeRule()

    private val context: Application = ApplicationProvider.getApplicationContext()

    private fun entry(
        id: String,
        title: String,
        content: String = "内容",
        scope: LoreScope = LoreScope.BOOK,
        bookId: Long? = 7L,
        enabled: Boolean = true,
        isConstant: Boolean = false,
        keys: List<String> = emptyList(),
        order: Int = 100
    ) = LoreEntry(
        id = id,
        title = title,
        scope = scope,
        bookId = bookId,
        enabled = enabled,
        isConstant = isConstant,
        keys = keys,
        content = content,
        order = order
    )

    private fun setSheet(
        entries: List<LoreEntry>,
        busy: Boolean = false,
        error: String? = null,
        onSave: (LoreEntry) -> Unit = {},
        onDelete: (String) -> Unit = {},
        onToggle: (String, Boolean) -> Unit = { _, _ -> },
        onDuplicate: (LoreEntry) -> Unit = {},
        onImport: (List<LoreEntry>) -> Unit = {},
        onDismiss: () -> Unit = {}
    ) {
        compose.setContent {
            MaterialTheme {
                Surface {
                    BookLoreSettingsContent(
                        bookId = 7L,
                        entries = entries,
                        busy = busy,
                        error = error,
                        onSave = onSave,
                        onDelete = onDelete,
                        onToggle = onToggle,
                        onDuplicate = onDuplicate,
                        onImport = onImport,
                        onDismiss = onDismiss
                    )
                }
            }
        }
    }

    @Test fun onlyListsCurrentBookEntriesWithCountsAndBadges() {
        setSheet(
            entries = listOf(
                entry("b1", "雨夜斗笠", content = "黑色斗笠与蓑衣", keys = listOf("斗笠")),
                entry("b2", "门派徽记", content = "青云宗徽记", isConstant = true, enabled = false),
                entry("g1", "全局画风", scope = LoreScope.GLOBAL, bookId = null),
                entry("o1", "另一本书", bookId = 9L)
            )
        )

        compose.onNodeWithTag("book-lore-sheet").assertIsDisplayed()
        compose.onNodeWithText("本书视觉设定").assertIsDisplayed()
        compose.onNodeWithTag("book-lore-summary").assertTextEquals("启用 1 / 共 2 条")
        compose.onNodeWithTag("book-lore-row-b1").assertExists()
        compose.onNodeWithTag("book-lore-row-b2").assertExists()
        compose.onNodeWithTag("book-lore-row-g1").assertDoesNotExist()
        compose.onNodeWithTag("book-lore-row-o1").assertDoesNotExist()
        compose.onNodeWithText("触发 1 词 · 黑色斗笠与蓑衣").assertExists()
        compose.onNodeWithText("常驻 · 青云宗徽记").assertExists()
    }

    @Test fun globalEntriesDoNotLeakIntoBookSheet() {
        setSheet(entries = listOf(entry("g1", "全局画风", scope = LoreScope.GLOBAL, bookId = null)))

        compose.onNodeWithTag("book-lore-summary").assertTextEquals("启用 0 / 共 0 条")
        compose.onNodeWithTag("book-lore-empty").assertIsDisplayed()
        compose.onNodeWithTag("book-lore-row-g1").assertDoesNotExist()
        compose.onNodeWithTag("book-lore-empty-add").performClick()
        compose.onNodeWithText(context.getString(R.string.visual_lore_editor_new)).assertIsDisplayed()
    }

    @Test fun filtersAndSearchNarrowTheVisibleEntries() {
        setSheet(
            entries = listOf(
                entry("b1", "雨夜斗笠", content = "黑色斗笠与蓑衣", keys = listOf("斗笠")),
                entry("b2", "门派徽记", content = "青云宗徽记", isConstant = true, enabled = false)
            )
        )

        compose.onNodeWithTag("book-lore-filter-enabled").performScrollTo().performClick()
        compose.onNodeWithTag("book-lore-row-b1").assertExists()
        compose.onNodeWithTag("book-lore-row-b2").assertDoesNotExist()

        compose.onNodeWithTag("book-lore-filter-disabled").performScrollTo().performClick()
        compose.onNodeWithTag("book-lore-row-b1").assertDoesNotExist()
        compose.onNodeWithTag("book-lore-row-b2").assertExists()

        compose.onNodeWithTag("book-lore-filter-all").performScrollTo().performClick()
        compose.onNodeWithTag("book-lore-search").performScrollTo().performTextReplacement("斗笠")
        compose.onNodeWithTag("book-lore-row-b1").assertExists()
        compose.onNodeWithTag("book-lore-row-b2").assertDoesNotExist()

        compose.onNodeWithTag("book-lore-search").performTextReplacement("徽记")
        compose.onNodeWithTag("book-lore-row-b2").assertExists()
        compose.onNodeWithTag("book-lore-row-b1").assertDoesNotExist()

        compose.onNodeWithTag("book-lore-search").performTextReplacement("不存在的词")
        compose.onNodeWithTag("book-lore-no-results").assertExists()
    }

    @Test fun addOpensDialogWithBookScopeAndSavesNewEntry() {
        var saved: LoreEntry? = null
        setSheet(entries = emptyList(), onSave = { saved = it })

        compose.onNodeWithTag("book-lore-add").performClick()
        compose.onNodeWithText(context.getString(R.string.visual_lore_editor_new)).assertIsDisplayed()
        compose.onNodeWithTag("lore-field-title").performScrollTo().performTextReplacement(" 雨夜斗笠 ")
        compose.onNodeWithTag("lore-field-content").performScrollTo().performTextReplacement(" 黑色斗笠 ")
        compose.onNodeWithTag("lore-save").performClick()

        val actual = checkNotNull(saved)
        assertEquals("雨夜斗笠", actual.title)
        assertEquals("黑色斗笠", actual.content)
        assertEquals(LoreScope.BOOK, actual.scope)
        assertEquals(7L, actual.bookId)
        assertTrue(actual.enabled)
    }

    @Test fun rowClickEditsThroughDialogAndForcesBookScope() {
        var saved: LoreEntry? = null
        setSheet(entries = listOf(entry("b1", "雨夜斗笠", content = "黑色斗笠")), onSave = { saved = it })

        compose.onNodeWithTag("book-lore-row-b1").performScrollTo().performClick()
        compose.onNodeWithTag("lore-field-title").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.visual_lore_editor_edit)).assertIsDisplayed()
        // 即使用户在弹窗内点了「全局」，本书抽屉也强制写回本书作用域。
        compose.onNodeWithTag("lore-scope-global").performScrollTo().performClick()
        compose.onNodeWithTag("lore-save").performClick()

        val actual = checkNotNull(saved)
        assertEquals("b1", actual.id)
        assertEquals(LoreScope.BOOK, actual.scope)
        assertEquals(7L, actual.bookId)
        assertEquals("雨夜斗笠", actual.title)
    }

    @Test fun switchTogglesAndMenuDuplicatesEntry() {
        var toggled: Pair<String, Boolean>? = null
        var duplicated: LoreEntry? = null
        setSheet(
            entries = listOf(entry("b1", "雨夜斗笠", content = "黑色斗笠")),
            onToggle = { id, on -> toggled = id to on },
            onDuplicate = { duplicated = it }
        )

        compose.onNodeWithTag("book-lore-enabled-b1").performScrollTo().performClick()
        assertEquals("b1" to false, toggled)

        compose.onNodeWithTag("book-lore-more-b1").performScrollTo().performClick()
        compose.onNodeWithTag("book-lore-duplicate-b1").performClick()
        assertEquals("b1", duplicated?.id)
    }

    @Test fun deleteRequiresConfirmation() {
        val deleted = mutableListOf<String>()
        setSheet(entries = listOf(entry("b1", "雨夜斗笠")), onDelete = { deleted += it })

        compose.onNodeWithTag("book-lore-more-b1").performScrollTo().performClick()
        compose.onNodeWithTag("book-lore-delete-b1").performClick()
        compose.onNodeWithText(context.getString(R.string.visual_lore_delete_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.common_cancel)).performClick()
        assertTrue(deleted.isEmpty())

        compose.onNodeWithTag("book-lore-more-b1").performScrollTo().performClick()
        compose.onNodeWithTag("book-lore-delete-b1").performClick()
        compose.onNodeWithTag("book-lore-delete-confirm").performClick()
        assertEquals(listOf("b1"), deleted)
    }
}

/** 跨章/未知章选段请求归一化：chapterIndex < 0 时补齐为已解析章节，其余保持原有过滤语义。 */
class BookLoreSettingsSheetNormalizationTest {
    private fun request(
        bookId: Long,
        chapterIndex: Int,
        chapterMode: Boolean = false,
        editHint: String? = null
    ) = ReaderIllustrationRequest(
        bookId = bookId,
        chapterIndex = chapterIndex,
        passages = listOf(ReaderIllustrationPassage("p1", 0, 4, "选段", "{}")),
        chapterMode = chapterMode,
        editHint = editHint
    )

    @Test fun unknownChapterRequestIsNormalizedToResolvedChapter() {
        val normalized = normalizeIllustrationRequest(request(7L, -1), bookId = 7L, chapterIndex = 3)

        assertNotNull(normalized)
        assertEquals(3, normalized!!.chapterIndex)
        assertEquals(7L, normalized.bookId)
        assertEquals("p1", normalized.passages.single().id)
    }

    @Test fun matchingChapterRequestIsKeptAsIs() {
        val original = request(7L, 3)
        assertSame(original, normalizeIllustrationRequest(original, 7L, 3))
    }

    @Test fun otherBookOrOtherChapterRequestIsDropped() {
        assertNull(normalizeIllustrationRequest(request(8L, -1), bookId = 7L, chapterIndex = 3))
        assertNull(normalizeIllustrationRequest(request(7L, 2), bookId = 7L, chapterIndex = 3))
    }

    @Test fun chapterModeFlagSurvivesNormalization() {
        val normalized = normalizeIllustrationRequest(
            request(7L, -1, chapterMode = true),
            bookId = 7L,
            chapterIndex = 5
        )
        assertEquals(5, normalized!!.chapterIndex)
        assertTrue(normalized.chapterMode)
    }

    @Test fun bookLoreImportEntriesForceBookScopeAndBookId() {
        val imported = bookLoreImportEntries(
            listOf(
                LoreEntry(id = "g1", title = "全局条目", scope = LoreScope.GLOBAL, bookId = null, content = "内容"),
                LoreEntry(id = "o1", title = "别的书条目", scope = LoreScope.BOOK, bookId = 9L, content = "内容")
            ),
            bookId = 7L
        )

        assertEquals(2, imported.size)
        assertTrue(imported.all { it.scope == LoreScope.BOOK })
        assertTrue(imported.all { it.bookId == 7L })
    }
}