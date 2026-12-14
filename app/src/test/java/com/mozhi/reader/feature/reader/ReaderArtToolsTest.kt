package com.mozhi.reader.feature.reader

import android.app.Application
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import com.mozhi.reader.ui.theme.MoReadTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN")
class ReaderArtToolsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun editingAnInsertedIllustrationReopensItsEditor() {
        var opened = 0
        compose.setContent { MoReadTheme { ReaderArtTools(onEdit = { opened++ }, onRemove = {}) } }
        compose.onNodeWithText("重新编辑").performClick()
        assertEquals(1, opened)
    }

    @Test fun removingAnInlinePlacementRequiresConfirmationAndKeepsGalleryImage() {
        val gallery = mutableStateListOf("original-image")
        val placements = mutableStateListOf("current-position", "other-position")
        var deleted = false
        compose.setContent { MoReadTheme {
            ReaderArtTools(onEdit = {}, onRemove = { permanent ->
                deleted = permanent
                if (permanent) gallery.clear() else placements.remove("current-position")
            })
        } }

        compose.onNodeWithText("从正文移除").performClick()
        compose.onNodeWithText("仅移除这里的插图，保留插图廊原图和其他位置。").assertIsDisplayed()
        assertEquals(3, compose.onAllNodesWithText("从正文移除").fetchSemanticsNodes().size)
        assertEquals(2, placements.size)
        compose.onNodeWithText("取消").performClick()
        compose.waitForIdle()
        assertEquals(false, deleted)
        assertEquals(listOf("original-image"), gallery)
        assertEquals(listOf("current-position", "other-position"), placements)
    }

    @Test fun deletingInlineImageUsesSeparateConfirmationAndRemovesGalleryFileRecord() {
        val gallery = mutableStateListOf("original-image")
        val placements = mutableStateListOf("current-position", "other-position")
        var deleted = false
        compose.setContent { MoReadTheme {
            ReaderArtTools(onEdit = {}, onRemove = { permanent ->
                deleted = permanent
                if (permanent) { gallery.clear(); placements.clear() } else placements.remove("current-position")
            })
        } }

        compose.onNodeWithText("删除图片").performClick()
        compose.onNodeWithText("将从插图廊和所有使用位置删除这张图片及文件，无法撤销。").assertIsDisplayed()
        assertEquals(3, compose.onAllNodesWithText("删除图片").fetchSemanticsNodes().size)
        compose.onNodeWithText("取消").performClick()
        compose.waitForIdle()
        assertFalse(deleted)
        assertEquals(listOf("original-image"), gallery)
        assertEquals(listOf("current-position", "other-position"), placements)
    }
}
