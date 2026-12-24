package com.mozhi.reader.feature.illustrationv2

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.core.characteranalysis.CharacterRole
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.TtsVoiceEntity
import com.mozhi.reader.feature.characters.UnifiedCharacterCard
import com.mozhi.reader.feature.characters.UnifiedCharacterCardRow
import com.mozhi.reader.feature.characters.UnifiedCharacterDetailContent
import com.mozhi.reader.feature.characters.UnifiedCharacterHeader
import com.mozhi.reader.feature.reader.ReaderIllustrationViewerContent
import com.mozhi.reader.feature.reader.ReaderIllustrationViewerPlan
import com.mozhi.reader.feature.reader.ReaderIllustrationViewerSlot
import com.mozhi.reader.ui.components.MoReadBackdrop
import com.mozhi.reader.ui.theme.AppearanceSettings
import com.mozhi.reader.ui.theme.MoReadTheme
import com.mozhi.reader.ui.theme.ThemeMode
import java.io.File
import org.junit.AfterClass
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SceneWeaveUiPreviewTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private fun writeImage(name: String, top: Int, bottom: Int, accent: Int): String {
        val w = 360
        val h = 520
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), top, bottom, Shader.TileMode.CLAMP)
        })
        c.drawCircle(w * 0.56f, h * 0.36f, w * 0.17f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent })
        return File(tmp.root, "$name.png").also { out ->
            out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
            bmp.recycle()
        }.absolutePath
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        Thread.sleep(200)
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
                MoReadBackdrop { content() }
            }
        }
    }

    private fun sampleCard(avatarPath: String?) = UnifiedCharacterCard(
        characterKey = "linwan",
        name = "林晚",
        aliases = "晚晚, 小林, 清霜姑娘, 枕雨客",
        gender = "FEMALE",
        permanentAppearance = "银色长发及腰，琥珀色瞳孔，左眼角一颗极淡的泪痣",
        defaultOutfit = "月白色立领长衫，深靛色披肩，木质发簪",
        outfitCleared = false,
        legacyAppearance = "",
        appearanceLocked = true,
        confirmed = true,
        sinceChapter = 0,
        referenceIds = listOfNotNull(avatarPath),
        primaryImagePath = avatarPath,
        looksCount = 3,
        voiceEngine = "AI",
        voiceId = "v-qingleng",
        voiceLabel = "清冷御姐 · 岚",
        audiobookRoleId = 1L,
        narrativeRole = CharacterRole.PROTAGONIST
    )

    private fun renderList(dark: Boolean, name: String) {
        val avatar = writeImage("avatar-$name", Color.rgb(72, 86, 112), Color.rgb(198, 182, 166), Color.rgb(245, 224, 192))
        val lead = sampleCard(avatar)
        val cast = listOf(
            lead,
            lead.copy(
                characterKey = "shenyan", name = "沈砚", aliases = "砚兄", gender = "MALE",
                permanentAppearance = "乌黑短发，灰蓝眼眸，眉骨微锋利",
                defaultOutfit = "", outfitCleared = true,
                referenceIds = emptyList(), primaryImagePath = null,
                looksCount = 1, voiceLabel = "沉稳青年 · 墨",
                narrativeRole = null, appearanceLocked = false
            ),
            lead.copy(
                characterKey = "suqingtang", name = "苏清棠", aliases = "棠儿, 掌柜娘子", gender = "FEMALE",
                permanentAppearance = "栗色盘发，丹凤眼，神情温婉干练",
                defaultOutfit = "藕荷色褙子，青玉簪", outfitCleared = false,
                referenceIds = emptyList(), primaryImagePath = null,
                looksCount = 2, voiceLabel = "温柔知性 · 栀",
                narrativeRole = null, appearanceLocked = true
            ),
            lead.copy(
                characterKey = "lumingyuan", name = "陆明远", aliases = "陆大人", gender = "MALE",
                permanentAppearance = "鬓角微霜，目光沉静，左眉有细疤",
                defaultOutfit = "玄青官袍，犀角玉带", outfitCleared = false,
                referenceIds = emptyList(), primaryImagePath = null,
                looksCount = 1, voiceLabel = "浑厚中年 · 岳",
                narrativeRole = null, appearanceLocked = false
            ),
            lead.copy(
                characterKey = "zhouyi", name = "周姨", aliases = "乳母", gender = "FEMALE",
                permanentAppearance = "银灰发髻，笑纹柔和，嗓音亲切",
                defaultOutfit = "暗花布袄，素色围裙", outfitCleared = false,
                referenceIds = emptyList(), primaryImagePath = null,
                looksCount = 0, voiceLabel = "慈祥长者 · 慈",
                narrativeRole = null, appearanceLocked = false
            ),
            lead.copy(
                characterKey = "aqing", name = "阿青", aliases = "小书童", gender = "MALE",
                permanentAppearance = "圆脸短发，眸色清亮，笑时露小虎牙",
                defaultOutfit = "灰蓝短褐，布鞋", outfitCleared = false,
                referenceIds = emptyList(), primaryImagePath = null,
                looksCount = 1, voiceLabel = "朝气少年 · 溪",
                narrativeRole = null, appearanceLocked = false
            )
        )
        themed(dark) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 28.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                UnifiedCharacterHeader(
                    count = cast.size, pendingAnalysisCount = 1, lockableCount = 2, outfitCount = 4, busy = false,
                    onAddNew = {}, onExtractChapters = {}, onAutoFillVoices = {},
                    onImportPack = {}, onExportPack = {}
                )
                cast.forEach { card ->
                    UnifiedCharacterCardRow(card, onClick = {}, onPreviewVoice = {})
                }
            }
        }
        capture(name)
    }

    private fun renderDetail(dark: Boolean, name: String) {
        val ref1 = writeImage("ref1-$name", Color.rgb(58, 72, 98), Color.rgb(185, 164, 148), Color.rgb(250, 228, 198))
        val card = sampleCard(ref1)
        val looks = listOf(
            LookSpec("l1", "linwan", "林晚", 0, "月白色立领长衫，雨夜撑油纸伞", source = "manual"),
            LookSpec("l2", "linwan", "林晚", 4, "素黑斗篷，长发束成高马尾", source = "manual")
        )
        val voices = listOf(TtsVoiceEntity(voiceId = "v-qingleng", providerHint = "minimax", displayName = "清冷御姐 · 岚", tags = "温柔, 叙事"))
        themed(dark) {
            UnifiedCharacterDetailContent(
                card = card, looks = looks,
                gallery = listOf(IllustrationEntity(id = 1L, bookId = 1L, chapterIndex = 0, charOffset = 0, sourceText = "", prompt = "", imagePath = ref1, createdByPersonaId = null, createdAt = 1L)),
                chapterTitles = mapOf(0 to "初雪", 4 to "夜渡"),
                aiVoices = voices, systemVoices = emptyList()
            )
        }
        capture(name)
    }

    private fun renderCompare(dark: Boolean, name: String) {
        val v1 = writeImage("cmp-v1-$name", Color.rgb(42, 54, 78), Color.rgb(112, 128, 148), Color.rgb(225, 204, 168))
        val v2 = writeImage("cmp-v2-$name", Color.rgb(74, 48, 66), Color.rgb(198, 142, 120), Color.rgb(255, 226, 178))
        val plan = ReaderIllustrationViewerPlan(
            paths = listOf(v1, v2),
            initialIndex = 1,
            slots = listOf(
                ReaderIllustrationViewerSlot("10", "10", 0, 2),
                ReaderIllustrationViewerSlot("10", "11", 1, 2)
            )
        )
        themed(dark) {
            ReaderIllustrationViewerContent(
                plan = plan,
                adoptedVersionIds = mapOf("10" to "10"),
                initialCompareOpen = true
            )
        }
        capture(name)
    }

    @Test fun sceneWeave01CharacterListLight() = renderList(false, "01_character_list_light")
    @Test fun sceneWeave01CharacterListDark() = renderList(true, "01_character_list_dark")
    @Test fun sceneWeave02CharacterDetailLight() = renderDetail(false, "02_character_detail_light")
    @Test fun sceneWeave02CharacterDetailDark() = renderDetail(true, "02_character_detail_dark")
    @Test fun sceneWeave02bCharacterDetailBottomLight() = renderDetailBottom(false, "02b_character_detail_bottom_light")
    @Test fun sceneWeave02bCharacterDetailBottomDark() = renderDetailBottom(true, "02b_character_detail_bottom_dark")
    @Test fun sceneWeave03CurtainCompareLight() = renderCompare(false, "03_curtain_compare_light")
    @Test fun sceneWeave03CurtainCompareDark() = renderCompare(true, "03_curtain_compare_dark")

    private fun renderDetailBottom(dark: Boolean, name: String) {
        val ref1 = writeImage("refb-$name", Color.rgb(58, 72, 98), Color.rgb(185, 164, 148), Color.rgb(250, 228, 198))
        val card = sampleCard(ref1)
        val looks = listOf(
            LookSpec("l1", "linwan", "林晚", 0, "月白色立领长衫，雨夜撑油纸伞", source = "manual"),
            LookSpec("l2", "linwan", "林晚", 4, "素黑斗篷，长发束成高马尾", source = "manual")
        )
        val voices = listOf(TtsVoiceEntity(voiceId = "v-qingleng", providerHint = "minimax", displayName = "清冷御姐 · 岚", tags = "温柔, 叙事"))
        themed(dark) {
            UnifiedCharacterDetailContent(
                card = card, looks = looks,
                gallery = listOf(IllustrationEntity(id = 1L, bookId = 1L, chapterIndex = 0, charOffset = 0, sourceText = "", prompt = "", imagePath = ref1, createdByPersonaId = null, createdAt = 1L)),
                chapterTitles = mapOf(0 to "初雪", 4 to "夜渡"),
                aiVoices = voices, systemVoices = emptyList()
            )
        }
        compose.onNodeWithTag("unified-detail-save").performScrollTo()
        capture(name)
    }

    companion object {
        private val OUT_DIR = File("build/outputs/ui-preview/sceneweave")

        @JvmStatic @AfterClass fun writeGalleryIndex() {
            val files = OUT_DIR.listFiles { f -> f.extension == "png" }?.sortedBy { it.name }.orEmpty()
            if (files.isEmpty()) return
            val cards = files.joinToString("\n") { f ->
                "<div class='card'><h3>${f.nameWithoutExtension}</h3><img src='${f.name}'/></div>"
            }
            File(OUT_DIR, "index.html").writeText(
                "<!doctype html><html><head><meta charset='utf-8'><title>SceneWeave UI Preview</title>" +
                    "<style>body{font-family:system-ui;background:#f4f1ea;padding:24px}.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(300px,1fr));gap:18px}.card{background:#fff;border-radius:14px;padding:12px;box-shadow:0 2px 10px rgba(0,0,0,.06)}img{width:100%;border-radius:8px}</style>" +
                    "</head><body><h2>SceneWeave Batch 1 · Light & Dark Preview</h2><div class='grid'>$cards</div></body></html>"
            )
        }
    }
}
