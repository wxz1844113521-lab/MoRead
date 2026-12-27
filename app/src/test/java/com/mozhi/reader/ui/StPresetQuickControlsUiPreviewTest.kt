package com.mozhi.reader.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.ai.stpreset.StPresetEntry
import com.mozhi.reader.ai.stpreset.StPresetQuickControlApplier
import com.mozhi.reader.feature.illustrationv2.center.StPresetEditorDialog
import com.mozhi.reader.feature.settings.GlobalStPresetFlatSection
import com.mozhi.reader.ui.components.MoReadBackdrop
import com.mozhi.reader.ui.theme.AppearanceSettings
import com.mozhi.reader.ui.theme.MoReadTheme
import com.mozhi.reader.ui.theme.ThemeMode
import java.io.File
import org.junit.AfterClass
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StPresetQuickControlsUiPreviewTest {

    @get:Rule val compose = createComposeRule()

    private fun capture(name: String) {
        compose.waitForIdle()
        Thread.sleep(160)
        compose.waitForIdle()
        compose.runOnIdle {
            val views = WindowInspector.getGlobalWindowViews().filter { it.isShown && it.width > 0 && it.height > 0 }
            val base = views.first()
            val bitmap = Bitmap.createBitmap(base.width, base.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val baseLoc = IntArray(2)
            base.getLocationOnScreen(baseLoc)
            val loc = IntArray(2)
            views.forEach { view ->
                view.getLocationOnScreen(loc)
                canvas.save()
                canvas.translate((loc[0] - baseLoc[0]).toFloat(), (loc[1] - baseLoc[1]).toFloat())
                view.draw(canvas)
                canvas.restore()
            }
            OUT_DIR.mkdirs()
            val file = File(OUT_DIR, "$name.png")
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            assertTrue("Expected non-empty screenshot: ${file.name}", file.length() > 0)
        }
    }

    private fun themed(dark: Boolean, content: @Composable () -> Unit) {
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT)) {
                MoReadBackdrop { Surface(Modifier.fillMaxSize()) { content() } }
            }
        }
    }

    private fun richQuickDoc(): StPresetDocument {
        val base = StPresetDocument(
            id = "st-rich",
            name = "双核分镜预设",
            entries = listOf(
                StPresetEntry(
                    identifier = "cfg-01",
                    name = "[#01·参数面板]",
                    role = "system",
                    enabled = true,
                    content = "{@setvar::生图数量::4@}\n{@setvar::高潮页数量::1@}\n{@setvar::气泡开关::开@}\n{@setvar::彩蛋开关::关@}\n" +
                        "{@setvar::长规则说明::<rules>这是写给模型看的多行长文本说明\n默认收起在高级参数折叠区</rules>@}"
                ),
                StPresetEntry("zhjgate__engine_single__05", "[#05·互斥2选1｜引擎：单格]", "system", true, "单格导语"),
                StPresetEntry("zhjgate__engine_multi__05", "[#05·互斥2选1｜引擎：多格]", "system", false, "多格导语"),
                StPresetEntry("zhjgate__carrier_single_cg__12", "[#12·单格载体｜插画]", "system", true, "插画"),
                StPresetEntry("zhjgate__carrier_single_poster__12", "[#12·单格载体｜海报]", "system", false, "海报"),
                StPresetEntry("zhjgate__bubble_on__09", "[#09·气泡｜开启]", "system", true, "气泡开"),
                StPresetEntry("zhjgate__bubble_off__09", "[#09·气泡｜关闭]", "system", false, "气泡关"),
                StPresetEntry("zhjgate__egg_on__17", "[#17·彩蛋｜开启]", "system", false, "彩蛋开"),
                StPresetEntry("zhjgate__egg_off__17", "[#17·彩蛋｜关闭]", "system", true, "彩蛋关")
            )
        )
        return StPresetQuickControlApplier.saveSnapshot(base, "日常单格", nowMillis = 1000L)
    }

    private fun lightDoc(): StPresetDocument = StPresetDocument(
        id = "st-light",
        name = "轻量通用模板",
        entries = listOf(
            StPresetEntry("e1", "系统设定", "system", true, "按章节节奏输出分镜"),
            StPresetEntry("e2", "章节正文", "user", true, "{{正文}}")
        )
    )

    private fun renderEditorQuickTab(dark: Boolean, name: String) {
        val rich = richQuickDoc()
        themed(dark) {
            StPresetEditorDialog(
                presets = listOf(rich, lightDoc()),
                activePresetId = rich.id,
                busy = false,
                error = null,
                onDismiss = {},
                onSelectPreset = {},
                onSavePreset = {},
                onDeletePreset = {},
                onRenamePreset = { _, _ -> },
                onExportPreset = {},
                onImportPreset = {},
                initialSelectedId = rich.id
            )
        }
        compose.onNodeWithTag("st-editor-dialog").assertIsDisplayed()
        compose.onNodeWithTag("st-editor-mode-switcher").assertIsDisplayed()
        compose.onNodeWithTag("st-quick-controls-tab").assertIsDisplayed()
        compose.onNodeWithTag("st-quick-snapshot-row").assertIsDisplayed()
        compose.onNodeWithTag("st-quick-mutex-section").assertIsDisplayed()
        compose.onNodeWithTag("st-quick-vars-section").assertIsDisplayed()
        capture(name)
    }

    private fun renderEditorEntriesAndMutexModal(dark: Boolean, name: String) {
        val rich = richQuickDoc()
        themed(dark) {
            StPresetEditorDialog(
                presets = listOf(rich),
                activePresetId = rich.id,
                busy = false,
                error = null,
                onDismiss = {},
                onSelectPreset = {},
                onSavePreset = {},
                onDeletePreset = {},
                onRenamePreset = { _, _ -> },
                onExportPreset = {},
                onImportPreset = {},
                initialSelectedId = rich.id
            )
        }
        compose.onNodeWithTag("st-editor-tab-entries").performClick()
        compose.onNodeWithTag("st-editor-manage-mutex").assertIsDisplayed()
        capture(name)
    }

    private fun renderLightweightEditorWithoutSwitcher(dark: Boolean, name: String) {
        val light = lightDoc()
        themed(dark) {
            StPresetEditorDialog(
                presets = listOf(light),
                activePresetId = light.id,
                busy = false,
                error = null,
                onDismiss = {},
                onSelectPreset = {},
                onSavePreset = {},
                onDeletePreset = {},
                onRenamePreset = { _, _ -> },
                onExportPreset = {},
                onImportPreset = {},
                initialSelectedId = light.id
            )
        }
        compose.onNodeWithTag("st-editor-dialog").assertIsDisplayed()
        compose.onNodeWithTag("st-editor-mode-switcher").assertDoesNotExist()
        compose.onNodeWithTag("st-editor-add-entry").assertIsDisplayed()
        capture(name)
    }

    private fun renderOuterMenuWithSnapshotOption(dark: Boolean, name: String) {
        val rich = richQuickDoc()
        val light = lightDoc()
        themed(dark) {
            Box(Modifier.fillMaxSize().padding(16.dp)) {
                GlobalStPresetFlatSection(
                    presets = listOf(rich, light),
                    activeId = rich.id,
                    busy = false,
                    onSelect = {},
                    onEditEntries = {},
                    onRename = {},
                    onExport = {},
                    onDelete = {},
                    onQuickSwitchSnapshot = {}
                )
            }
        }
        compose.onNodeWithTag("global-st-more-${rich.id}").performClick()
        compose.onNodeWithTag("global-st-switch-snapshot-${rich.id}").assertIsDisplayed()
        capture(name)
    }

    private fun priCrossGateDoc(): StPresetDocument {
        val base = StPresetDocument(
            id = "st-pri-24",
            name = "pri双核全体验24",
            entries = listOf(
                StPresetEntry(
                    identifier = "cfg-01",
                    name = "[#01·参数面板]",
                    role = "system",
                    enabled = true,
                    content = listOf(
                        "{@setvar::默认单章张数::2@}",
                        "{@setvar::气泡开关::开@}",
                        "{@setvar::彩蛋开关::关@}",
                        "//* 拍立得三档款式状态（轻小表情[现款默认] / 浓Emo贴纸 / 纯净无字） *//",
                        "{@setvar::拍立得风味档位::轻小表情@}",
                        "{@setvar::payload_tag::image_block@}",
                        "{@setvar::配额后缀英文长::, masterpiece, best quality, highly detailed lighting and framing rules@}"
                    ).joinToString("\n")
                ),
                StPresetEntry("zhjgate__engine_single__05", "[#05·互斥2选1｜引擎：单格]", "system", true, "单格总纲"),
                StPresetEntry("zhjgate__engine_multi__05", "[#05·互斥2选1｜引擎：多格]", "system", false, "多格总纲"),
                StPresetEntry("zhjgate__s_egg_on__06", "【勿动】[#06] 单格彩蛋开（含ToolCall）", "system", false, "单格彩蛋开"),
                StPresetEntry("zhjgate__s_egg_off__06", "【勿动】[#06] 单格彩蛋关（含ToolCall）", "system", true, "单格彩蛋关"),
                StPresetEntry("zhjgate__m_egg_on__06", "【勿动】[#06] 多格彩蛋开（含ToolCall）", "system", false, "多格彩蛋开"),
                StPresetEntry("zhjgate__m_egg_off__06", "【勿动】[#06] 多格彩蛋关（含ToolCall）", "system", false, "多格彩蛋关"),
                StPresetEntry("zhjgate__smode_rot_bub_on__42", "[#42] 15种漫画切法与载体专规", "system", true, "单格轮换有气泡"),
                StPresetEntry("zhjgate__smode_rot_bub_off__42", "[#42] 15种漫画切法与载体专规", "system", false, "单格轮换无气泡"),
                StPresetEntry("zhjgate__smode_cg_bub_on__42", "[#42] 15种漫画切法与载体专规", "system", false, "单格纯插图有气泡"),
                StPresetEntry("zhjgate__smode_cg_bub_off__42", "[#42] 15种漫画切法与载体专规", "system", false, "单格纯插图无气泡"),
                StPresetEntry("zhjgate__mmode_rot_bub_on__42", "[#42] 15种漫画切法与载体专规", "system", false, "多格轮换有气泡"),
                StPresetEntry("zhjgate__mmode_rot_bub_off__42", "[#42] 15种漫画切法与载体专规", "system", false, "多格轮换无气泡")
            )
        )
        return StPresetQuickControlApplier.saveSnapshot(base, "日常单格", nowMillis = 1000L)
    }

    private fun gpt26Doc(): StPresetDocument = StPresetDocument(
        id = "st-gpt26",
        name = "GPT 2.6 画面导演",
        entries = listOf(
            StPresetEntry("t1", "[#02·互斥4选1｜电影二次元] 画面基调：剧场版动漫电影质感", "system", true, "电影二次元"),
            StPresetEntry("t2", "[#02·互斥4选1｜轻小说插画] 画面基调：轻小说精致彩页", "system", false, "轻小说"),
            StPresetEntry("t3", "[#02·互斥4选1｜水墨国风] 画面基调：宣纸淡彩水墨留白", "system", false, "水墨"),
            StPresetEntry("t4", "[#02·互斥4选1｜赛博霓虹] 画面基调：高对比夜景霓虹", "system", false, "赛博"),
            StPresetEntry("f1", "[#03·互斥3选1｜角色情绪] 审美重心：角色微表情与眼神特写", "system", true, "角色情绪"),
            StPresetEntry("f2", "[#03·互斥3选1｜场景氛围] 审美重心：环境氛围与光影构图", "system", false, "场景氛围"),
            StPresetEntry("f3", "[#03·互斥3选1｜动作张力] 审美重心：动态透视与招式冲击", "system", false, "动作张力"),
            StPresetEntry(
                "v1",
                "[#01·参数面板]",
                "system",
                true,
                "{@setvar::默认单章张数::2@}\n//* 默认画幅（竖屏 / 横屏 / 方形） *//\n{@setvar::默认画幅比例::竖屏@}\n{@setvar::长规则协议::<rules>这是超过两行的详细构图与人物一致性长文本协议\n第二行详细约束镜头构图与色调连续性\n第三行确保角色外观与服饰细节不漂移</rules>@}"
            )
        )
    )

    private fun renderDocQuickTab(
        doc: StPresetDocument,
        dark: Boolean,
        name: String,
        expandAdvanced: Boolean = false
    ) {
        themed(dark) {
            StPresetEditorDialog(
                presets = listOf(doc),
                activePresetId = doc.id,
                busy = false,
                error = null,
                onDismiss = {},
                onSelectPreset = {},
                onSavePreset = {},
                onDeletePreset = {},
                onRenamePreset = { _, _ -> },
                onExportPreset = {},
                onImportPreset = {},
                initialSelectedId = doc.id
            )
        }
        compose.onNodeWithTag("st-editor-dialog").assertIsDisplayed()
        compose.onNodeWithTag("st-quick-controls-tab").assertIsDisplayed()
        if (expandAdvanced) {
            compose.onNodeWithTag("st-quick-advanced-section").performScrollTo().performClick()
        }
        capture(name)
    }

    @Test fun preview01QuickControlsLight() = renderEditorQuickTab(false, "01_quick_controls_light")
    @Test fun preview02QuickControlsDark() = renderEditorQuickTab(true, "02_quick_controls_dark")
    @Test fun preview03EntriesTabWithMutexLight() = renderEditorEntriesAndMutexModal(false, "03_entries_tab_light")
    @Test fun preview04LightPresetClassicLight() = renderLightweightEditorWithoutSwitcher(false, "04_light_preset_classic")
    @Test fun preview05OuterMenuSnapshotLight() = renderOuterMenuWithSnapshotOption(false, "05_outer_menu_snapshot_light")
    @Test fun preview06OuterMenuSnapshotDark() = renderOuterMenuWithSnapshotOption(true, "06_outer_menu_snapshot_dark")
    @Test fun preview07PriCrossGateLight() = renderDocQuickTab(priCrossGateDoc(), false, "07_pri_cross_gate_light")
    @Test fun preview08PriCrossGateDark() = renderDocQuickTab(priCrossGateDoc(), true, "08_pri_cross_gate_dark")
    @Test fun preview09Gpt26MutexAndAdvancedLight() = renderDocQuickTab(gpt26Doc(), false, "09_gpt26_advanced_light", expandAdvanced = true)
    @Test fun preview10Gpt26MutexAndAdvancedDark() = renderDocQuickTab(gpt26Doc(), true, "10_gpt26_advanced_dark", expandAdvanced = true)

    companion object {
        private val OUT_DIR = File("build/outputs/ui-preview/st-preset-quick-controls")

        @JvmStatic @AfterClass fun writeGalleryIndex() {
            val files = OUT_DIR.listFiles { f -> f.extension == "png" }?.sortedBy { it.name }.orEmpty()
            if (files.isEmpty()) return
            val cards = files.joinToString("\n") { f ->
                "<div class='card'><h3>${f.nameWithoutExtension}</h3><img src='${f.name}'/></div>"
            }
            File(OUT_DIR, "index.html").writeText(
                "<!doctype html><html><head><meta charset='utf-8'><title>ST Preset Quick Controls UI Preview</title>" +
                    "<style>body{font-family:system-ui;background:#f5f1e8;padding:24px}.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(300px,1fr));gap:18px}.card{background:#fff;border-radius:14px;padding:12px;box-shadow:0 2px 10px rgba(0,0,0,.06)}img{width:100%;border-radius:8px}</style>" +
                    "</head><body><h2>MoRead · ST Preset Quick Controls UI Preview</h2><div class='grid'>$cards</div></body></html>"
            )
        }
    }
}
