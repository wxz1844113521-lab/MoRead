package com.mozhi.reader.feature.worldbook

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.mozhi.reader.ai.worldbook.*
import com.mozhi.reader.core.worldbook.WorldbookLibrary
import com.mozhi.reader.ui.theme.*
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w320dp-h720dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WorldbookScreenTest {
    @get:Rule val compose = createComposeRule()
    private val document = WorldbookParser.parse("""{"name":"Safe fixture","entries":{
        "7":{"comment":"Scene rules","constant":true,"disable":false,"content":"Draw {{character}} near the window. Keep {soft light} literal."}
    }}""", "safe-fixture.json").document

    @Test fun narrowScreenShowsSourceAndDispatchesSwitchStageAndBinding() {
        var current by mutableStateOf(document)
        var enabled: Boolean? = null
        var chosenStage: WorldbookStage? = null
        var bound: String? = null
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
                WorldbookScreen(state(current), WorldbookScreenActions(
                    setEntryEnabled = { _, value -> enabled = value },
                    setEntryStage = { _, value -> chosenStage = value },
                    bindVariable = { _, _, value ->
                        bound = value
                        current = current.copy(entries = current.entries.map { it.copy(variableBindings = mapOf("character" to value)) })
                    }
                ), {})
            }
        }
        val list = compose.onNodeWithTag("secondary-page-list")
        list.performScrollToNode(hasTestTag("worldbook-switch-7"))
        compose.onNodeWithTag("worldbook-switch-7").performClick()
        assertEquals(false, enabled)
        list.performScrollToNode(hasTestTag("worldbook-stage-7"))
        compose.onNodeWithTag("worldbook-stage-7").performClick()
        compose.onNodeWithText("正向提示").performClick()
        assertEquals(WorldbookStage.POSITIVE, chosenStage)
        list.performScrollToNode(hasTestTag("worldbook-variable-7-character"))
        compose.onNodeWithTag("worldbook-variable-7-character").performTextReplacement("black hair, blue coat")
        assertEquals("black hair, blue coat", bound)
        screenshot("narrow-rule-editor")
    }

    @Test fun previewShowsUnresolvedVariablesAndDoesNotPerformAnyGeneration() {
        var refreshed = 0
        compose.setContent { MoReadTheme(AppearanceSettings(themeMode = ThemeMode.DARK)) {
            WorldbookScreen(state(document), WorldbookScreenActions(refreshPreview = { refreshed++ }), {})
        } }
        compose.onNodeWithText("刷新生效预览").performClick()
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasText("请绑定变量：character"))
        compose.onNodeWithText("请绑定变量：character").assertIsDisplayed()
        assertEquals(1, refreshed)
        screenshot("narrow-dark-unresolved-preview")
    }

    @Test fun emptyStateKeepsImportReachable() {
        var imported = 0
        compose.setContent { MoReadTheme {
            WorldbookScreen(WorldbookScreenState("book", WorldbookLibrary()),
                WorldbookScreenActions(importWorldbook = { imported++ }), {})
        } }
        compose.onNodeWithText("导入规则集").assertIsDisplayed().performClick()
        compose.onNodeWithText("尚未导入世界书。导入不会自动挂载到当前书籍。").assertIsDisplayed()
        assertEquals(1, imported)
        screenshot("narrow-empty")
    }

    @Test fun errorStateExposesExplicitBackupRecovery() {
        var recovered = 0
        compose.setContent { MoReadTheme {
            WorldbookScreen(WorldbookScreenState("book", WorldbookLibrary(warning = "Damaged private rules"), error = "Import failed"),
                WorldbookScreenActions(recoverBackup = { recovered++ }), {})
        } }
        compose.onNodeWithText("Damaged private rules").assertIsDisplayed()
        compose.onNodeWithText("从上次成功保存的备份恢复").performClick()
        assertEquals(1, recovered)
        screenshot("narrow-error")
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h480dp-mdpi")
    fun englishShortWindowKeepsMountActionReachable() {
        compose.setContent { MoReadTheme {
            WorldbookScreen(state(document).copy(library = WorldbookLibrary(listOf(document))), WorldbookScreenActions(), {})
        } }
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasText("Mount to this book"))
        compose.onNodeWithText("Mount to this book").assertIsDisplayed()
        screenshot("english-short-window")
    }

    private fun state(document: WorldbookDocument) = WorldbookScreenState("book",
        WorldbookLibrary(listOf(document), mapOf("book" to document.id)), document.id,
        WorldbookEffectiveEngine.preview(document, 1, true))

    private fun screenshot(name: String) = compose.runOnIdle {
        val view = WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 }
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val file = File("build/outputs/worldbook-visual/$name.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}
