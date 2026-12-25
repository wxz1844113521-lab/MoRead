package com.mozhi.reader.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.mozhi.reader.ai.novel.CharacterWardrobeEntry
import com.mozhi.reader.ai.novel.CharacterWardrobeItem
import com.mozhi.reader.core.characteranalysis.CharacterRole
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.feature.characters.UnifiedCharacterCard
import com.mozhi.reader.feature.characters.UnifiedCharacterCardRow
import com.mozhi.reader.feature.characters.UnifiedCharacterDetailContent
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
class UnifiedWardrobeCardUiPreviewTest {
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

    private fun makePortrait(tag: String, topColor: Int, bottomColor: Int): String {
        TMP_DIR.mkdirs()
        val file = File(TMP_DIR, "$tag.png")
        if (!file.exists()) {
            val bmp = Bitmap.createBitmap(120, 160, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = bottomColor
            canvas.drawRect(0f, 0f, 120f, 160f, paint)
            paint.color = topColor
            canvas.drawCircle(60f, 48f, 30f, paint)
            paint.color = Color.argb(90, 255, 255, 255)
            canvas.drawRoundRect(24f, 84f, 96f, 152f, 20f, 20f, paint)
            file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }
        return file.absolutePath
    }

    private fun sampleWardrobe(): CharacterWardrobeEntry {
        val baseImg = makePortrait("base", Color.rgb(225, 215, 200), Color.rgb(176, 162, 146))
        val crimsonImg = makePortrait("crimson", Color.rgb(218, 178, 172), Color.rgb(142, 46, 52))
        val indigoImg = makePortrait("indigo", Color.rgb(186, 198, 216), Color.rgb(52, 68, 102))
        return CharacterWardrobeEntry(
            characterKey = "linwan",
            characterName = "林晚",
            isProtagonist = true,
            baseSpritePath = baseImg,
            preferredChoice = "sig-crimson",
            items = listOf(
                CharacterWardrobeItem(
                    signature = StageSettings.BASE_OUTFIT_CHOICE,
                    characterKey = "linwan",
                    characterName = "林晚",
                    chapterIndex = 0,
                    outfit = "white dress",
                    summary = "",
                    imagePath = baseImg,
                    isDrawn = true,
                    isBase = true
                ),
                CharacterWardrobeItem(
                    signature = "sig-crimson",
                    characterKey = "linwan",
                    characterName = "林晚",
                    chapterIndex = 1,
                    outfit = "crimson silk gown",
                    summary = "绯红暗纹长裙，领口镶金线",
                    imagePath = crimsonImg,
                    isDrawn = true,
                    isPreferred = true
                ),
                CharacterWardrobeItem(
                    signature = "sig-indigo",
                    characterKey = "linwan",
                    characterName = "林晚",
                    chapterIndex = 3,
                    outfit = "indigo travel cloak",
                    summary = "靛青行旅斗篷，银扣披肩",
                    imagePath = indigoImg,
                    isDrawn = true
                ),
                CharacterWardrobeItem(
                    signature = "sig-rain",
                    characterKey = "linwan",
                    characterName = "林晚",
                    chapterIndex = 4,
                    outfit = "dark green rain cape",
                    summary = "墨青雨披，襟角沾有微雨",
                    isDrawn = false
                )
            )
        )
    }

    private fun sampleCard(entry: CharacterWardrobeEntry = sampleWardrobe()): UnifiedCharacterCard =
        UnifiedCharacterCard(
            characterKey = "linwan",
            name = "林晚",
            aliases = "晚儿",
            gender = "F",
            permanentAppearance = "及腰乌黑长发，杏眼微凉，右眼角一点浅痣",
            defaultOutfit = "素白交领长裙，腰系细银绦",
            outfitCleared = false,
            legacyAppearance = "",
            appearanceLocked = true,
            confirmed = true,
            sinceChapter = 0,
            referenceIds = entry.baseSpritePath?.let(::listOf).orEmpty(),
            primaryImagePath = entry.baseSpritePath,
            looksCount = 2,
            voiceEngine = "AI",
            voiceId = "v-linwan",
            voiceLabel = "清冷女声",
            audiobookRoleId = 1L,
            narrativeRole = CharacterRole.PROTAGONIST,
            wardrobeEntry = entry
        )

    private fun renderList(dark: Boolean, name: String) {
        val lead = sampleCard()
        val side = lead.copy(
            characterKey = "shenyan",
            name = "沈砚",
            aliases = "砚哥",
            gender = "M",
            permanentAppearance = "剑眉薄唇，身量清瘦",
            defaultOutfit = "玄墨常衫",
            looksCount = 0,
            voiceLabel = "沉稳男声",
            narrativeRole = null,
            primaryImagePath = null,
            wardrobeEntry = CharacterWardrobeEntry(
                characterKey = "shenyan",
                characterName = "沈砚",
                items = listOf(
                    CharacterWardrobeItem(StageSettings.BASE_OUTFIT_CHOICE, "shenyan", "沈砚", 0, "ink robe", "", isDrawn = true, isBase = true),
                    CharacterWardrobeItem("sig-snow", "shenyan", "沈砚", 2, "fur coat", "玄色大氅", isDrawn = false)
                )
            )
        )
        themed(dark) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 20.dp)) {
                UnifiedCharacterCardRow(card = lead, onClick = {}, onPreviewVoice = {})
                UnifiedCharacterCardRow(card = side, onClick = {}, onPreviewVoice = {})
            }
        }
        capture(name)
    }

    private fun renderDetail(dark: Boolean, name: String) {
        val entry = sampleWardrobe()
        val card = sampleCard(entry)
        themed(dark) {
            UnifiedCharacterDetailContent(
                card = card,
                wardrobeEntry = entry,
                onSelectWardrobeOutfit = { _, _ -> },
                onDrawWardrobeOutfit = {}
            )
        }
        capture(name)
    }

    @Test fun preview01WardrobeCardListLight() = renderList(false, "01_wardrobe_card_list_light")
    @Test fun preview01WardrobeCardListDark() = renderList(true, "01_wardrobe_card_list_dark")

    @Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w390dp-h1180dp-xxhdpi")
    @Test fun preview02WardrobeCardDetailLight() = renderDetail(false, "02_wardrobe_card_detail_light")

    @Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w390dp-h1180dp-xxhdpi")
    @Test fun preview02WardrobeCardDetailDark() = renderDetail(true, "02_wardrobe_card_detail_dark")

    companion object {
        private val OUT_DIR = File("build/outputs/ui-preview/v139-wardrobe-card")
        private val TMP_DIR = File("build/tmp/wardrobe-card-preview-assets")

        @JvmStatic @AfterClass fun writeGalleryIndex() {
            TMP_DIR.deleteRecursively()
            val files = OUT_DIR.listFiles { f -> f.extension == "png" }?.sortedBy { it.name }.orEmpty()
            if (files.isEmpty()) return
            val cards = files.joinToString("\n") { f ->
                "<div class='card'><h3>${f.nameWithoutExtension}</h3><img src='${f.name}'/></div>"
            }
            File(OUT_DIR, "index.html").writeText(
                "<!doctype html><html><head><meta charset='utf-8'><title>Unified Character Wardrobe Card Preview</title>" +
                    "<style>body{font-family:system-ui;background:#f4f1ea;padding:24px}.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(300px,1fr));gap:18px}.card{background:#fff;border-radius:14px;padding:12px;box-shadow:0 2px 10px rgba(0,0,0,.06)}img{width:100%;border-radius:8px}</style>" +
                    "</head><body><h2>MoRead Unified Character Card · Embedded Wardrobe Preview</h2><div class='grid'>$cards</div></body></html>"
            )
        }
    }
}
