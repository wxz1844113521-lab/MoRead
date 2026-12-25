package com.mozhi.reader.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.mozhi.reader.ai.novel.CharacterWardrobeEntry
import com.mozhi.reader.ai.novel.CharacterWardrobeItem
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.feature.reader.ReaderPalette
import com.mozhi.reader.feature.reader.ReaderWardrobeOutfitPickerSheet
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
class WardrobeInlineArtUiPreviewTest {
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
                MoReadBackdrop { content() }
            }
        }
    }

    private fun readerPalette(dark: Boolean) = ReaderPalette(
        background = if (dark) Color(0xFF151618) else Color(0xFFF6F2EA),
        onBackground = if (dark) Color(0xFFECE8DF) else Color(0xFF23201C),
        muted = if (dark) Color(0xFF9E988E) else Color(0xFF70685D),
        glass = if (dark) Color(0xFF1F2124) else Color(0xFFFFFFFF),
        glassStrong = if (dark) Color(0xFF1D1F22) else Color(0xFFFAF7F2),
        glassBorder = if (dark) Color(0xFF33363A) else Color(0xFFE0D9CC),
        accent = if (dark) Color(0xFFD6B985) else Color(0xFF6B5335),
        accentContainer = if (dark) Color(0xFF332C22) else Color(0xFFE9DFCE),
        onAccent = if (dark) Color(0xFF1A1610) else Color(0xFFFFFFFF),
        scrim = Color.Black.copy(alpha = 0.45f),
        isDark = dark
    )

    private fun sampleEntries(): List<CharacterWardrobeEntry> = listOf(
        CharacterWardrobeEntry(
            characterKey = "linwan",
            characterName = "林晚",
            isProtagonist = true,
            preferredChoice = "sig-crimson",
            items = listOf(
                CharacterWardrobeItem(
                    signature = StageSettings.BASE_OUTFIT_CHOICE,
                    characterKey = "linwan",
                    characterName = "林晚",
                    chapterIndex = 0,
                    outfit = "素白长衫与青玉发簪",
                    summary = "素白长衫与青玉发簪",
                    isDrawn = true,
                    isPreferred = false,
                    isBase = true
                ),
                CharacterWardrobeItem(
                    signature = "sig-crimson",
                    characterKey = "linwan",
                    characterName = "林晚",
                    chapterIndex = 1,
                    outfit = "crimson silk dress, gold hairpin",
                    summary = "绯红丝裙 · 金步摇",
                    isDrawn = true,
                    isPreferred = true
                ),
                CharacterWardrobeItem(
                    signature = "sig-winter",
                    characterKey = "linwan",
                    characterName = "林晚",
                    chapterIndex = 4,
                    outfit = "white wool cloak, blue scarf",
                    summary = "素白冬氅 · 靛青围巾",
                    isDrawn = false,
                    isPreferred = false
                )
            )
        ),
        CharacterWardrobeEntry(
            characterKey = "shenyan",
            characterName = "沈砚",
            isProtagonist = false,
            items = listOf(
                CharacterWardrobeItem(
                    signature = "sig-raincoat",
                    characterKey = "shenyan",
                    characterName = "沈砚",
                    chapterIndex = 2,
                    outfit = "dark navy rain cloak, silver clasp",
                    summary = "玄青雨披 · 银扣长袍",
                    isDrawn = false,
                    isPreferred = false
                )
            )
        )
    )

    private fun renderPicker(dark: Boolean, name: String) {
        val entries = sampleEntries()
        themed(dark) {
            Box(Modifier.fillMaxSize()) {
                ReaderWardrobeOutfitPickerSheet(
                    entries = entries,
                    matchedCharacterKeys = setOf("linwan"),
                    palette = readerPalette(dark),
                    busy = false,
                    onDismiss = {},
                    onAiFreeSwap = {},
                    onSelectOutfit = {}
                )
            }
        }
        compose.onNodeWithTag("reader-wardrobe-outfit-picker").assertIsDisplayed()
        compose.onNodeWithTag("reader-wardrobe-ai-free-swap").assertIsDisplayed()
        compose.onNodeWithTag("reader-wardrobe-item-linwan-sig-crimson").assertIsDisplayed()
        capture(name)
    }

    @Test fun wardrobePicker01Light() = renderPicker(false, "01_wardrobe_outfit_picker_light")
    @Test fun wardrobePicker01Dark() = renderPicker(true, "01_wardrobe_outfit_picker_dark")

    companion object {
        private val OUT_DIR = File("build/outputs/ui-preview/v139-wardrobe-art")

        @JvmStatic @AfterClass fun writeGalleryIndex() {
            val files = OUT_DIR.listFiles { f -> f.extension == "png" }?.sortedBy { it.name }.orEmpty()
            if (files.isEmpty()) return
            val cards = files.joinToString("\n") { f ->
                "<div class='card'><h3>${f.nameWithoutExtension}</h3><img src='${f.name}'/></div>"
            }
            File(OUT_DIR, "index.html").writeText(
                "<!doctype html><html><head><meta charset='utf-8'><title>v1.39 Wardrobe Outfit Picker Preview</title>" +
                    "<style>body{font-family:system-ui;background:#f5f1e8;padding:24px}.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(300px,1fr));gap:18px}.card{background:#fff;border-radius:14px;padding:12px;box-shadow:0 2px 10px rgba(0,0,0,.06)}img{width:100%;border-radius:8px}</style>" +
                    "</head><body><h2>MoRead v1.39 Swarm Agent 2 · Wardrobe Outfit Picker</h2><div class='grid'>$cards</div></body></html>"
            )
        }
    }
}
