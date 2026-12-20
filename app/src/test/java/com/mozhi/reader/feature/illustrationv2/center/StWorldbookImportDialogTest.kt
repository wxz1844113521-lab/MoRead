package com.mozhi.reader.feature.illustrationv2.center

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.R
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 世界书导入弹窗的作用域锁定：本书抽屉不得把条目误导入全局导致「导完消失」。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w411dp-h891dp-mdpi")
class StWorldbookImportDialogTest {
    @get:Rule val compose = createComposeRule()

    private val context: Application = ApplicationProvider.getApplicationContext()

    private val source = """{"entries":{"10":{"uid":10,"comment":"雨夜斗笠","constant":true,"disable":false,"key":"斗笠, 雨","keysecondary":[],"selectiveLogic":0,"use_regex":false,"order":100,"position":0,"content":"黑色斗笠与蓑衣"}}}"""

    @Test
    fun lockedBookScopeHidesScopeChipsAndForcesBookScopeOnImport() {
        var imported: List<LoreEntry>? = null
        compose.setContent {
            MaterialTheme {
                StWorldbookImportDialog(
                    source = source,
                    bookId = 7L,
                    busy = false,
                    onDismiss = {},
                    onImport = { imported = it },
                    lockedScope = LoreScope.BOOK
                )
            }
        }

        compose.onNodeWithText(context.getString(R.string.st_import_worldbook_scope)).assertDoesNotExist()
        compose.onNodeWithTag("st-import-scope-book").assertDoesNotExist()
        compose.onNodeWithTag("st-import-scope-global").assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.visual_lore_scope_global)).assertDoesNotExist()

        compose.onNodeWithTag("st-import-confirm").performClick()
        compose.waitForIdle()

        val entries = checkNotNull(imported)
        assertEquals(1, entries.size)
        assertEquals("雨夜斗笠", entries.single().title)
        assertEquals(LoreScope.BOOK, entries.single().scope)
        assertEquals(7L, entries.single().bookId)
    }

    @Test
    fun unlockedDialogStillOffersGlobalScopeAndExportsIt() {
        var imported: List<LoreEntry>? = null
        compose.setContent {
            MaterialTheme {
                StWorldbookImportDialog(
                    source = source,
                    bookId = 7L,
                    busy = false,
                    onDismiss = {},
                    onImport = { imported = it },
                    lockedScope = null
                )
            }
        }

        compose.onNodeWithTag("st-import-scope-book").assertIsDisplayed()
        compose.onNodeWithTag("st-import-scope-global").assertIsDisplayed().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("st-import-confirm").performClick()
        compose.waitForIdle()

        val entries = checkNotNull(imported)
        assertEquals(LoreScope.GLOBAL, entries.single().scope)
        assertNull(entries.single().bookId)
    }
}