package com.mozhi.reader.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.mozhi.reader.core.characteranalysis.CharacterRole
import com.mozhi.reader.feature.characters.UnifiedCharacterCard
import com.mozhi.reader.feature.characters.UnifiedCharacterDetailContent
import com.mozhi.reader.feature.illustrationv2.center.GalleryAnchorCandidate
import com.mozhi.reader.feature.illustrationv2.center.GalleryAnchorPickerDialog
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
class V141CharacterAnchorUiPreviewTest {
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
            val bmp = Bitmap.createBitmap(160, 210, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = bottomColor
            canvas.drawRect(0f, 0f, 160f, 210f, paint)
            paint.color = topColor
            canvas.drawCircle(80f, 68f, 40f, paint)
            paint.color = Color.argb(95, 255, 255, 255)
            canvas.drawRoundRect(34f, 118f, 126f, 200f, 24f, 24f, paint)
            file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }
        return file.absolutePath
    }

    private fun sampleCard(anchorPath: String?): UnifiedCharacterCard {
        val portrait = makePortrait("linwan_anchor", Color.rgb(228, 216, 202), Color.rgb(122, 92, 86))
        return UnifiedCharacterCard(
            characterKey = "linwan",
            name = "林晚",
            aliases = "阿晚、晚晚",
            gender = "FEMALE",
            permanentAppearance = "银白长发，琥珀色眼眸，左耳一枚细银环",
            defaultOutfit = "月白色长袖衬衫与浅灰百褶裙",
            outfitCleared = false,
            legacyAppearance = "",
            appearanceLocked = true,
            confirmed = true,
            sinceChapter = 0,
            referenceIds = listOf(portrait),
            primaryImagePath = portrait,
            looksCount = 2,
            voiceEngine = "AI",
            voiceId = "voice-soft",
            voiceLabel = "清透少女",
            audiobookRoleId = 1L,
            narrativeRole = CharacterRole.PROTAGONIST,
            visualAnchorPath = anchorPath
        )
    }

    private fun renderDetailAnchorLocked(dark: Boolean, name: String) {
        val anchor = makePortrait("linwan_anchor", Color.rgb(228, 216, 202), Color.rgb(122, 92, 86))
        val altRef = makePortrait("linwan_alt", Color.rgb(194, 204, 218), Color.rgb(64, 78, 106))
        val card = sampleCard(anchor).copy(referenceIds = listOf(altRef), primaryImagePath = altRef)
        themed(dark) {
            UnifiedCharacterDetailContent(
                card = card,
                visualAnchorPath = anchor,
                onLockVisualAnchor = {},
                onClearVisualAnchor = {}
            )
        }
        compose.onNodeWithTag("unified-anchor-strip").assertIsDisplayed()
        compose.onNodeWithTag("unified-anchor-locked-badge").assertIsDisplayed()
        compose.onNodeWithTag("unified-anchor-clear-btn").assertIsDisplayed()
        capture(name)
    }

    private fun renderDetailAnchorUnlocked(dark: Boolean, name: String) {
        val card = sampleCard(anchorPath = null)
        themed(dark) {
            UnifiedCharacterDetailContent(
                card = card,
                visualAnchorPath = null,
                onLockVisualAnchor = {},
                onClearVisualAnchor = {}
            )
        }
        compose.onNodeWithTag("unified-anchor-strip").assertIsDisplayed()
        compose.onNodeWithTag("unified-anchor-lock-btn").assertIsDisplayed()
        capture(name)
    }

    private fun renderGalleryAnchorPicker(dark: Boolean, name: String) {
        val image = makePortrait("gallery_pick", Color.rgb(222, 208, 192), Color.rgb(112, 74, 68))
        val other = makePortrait("other_anchor", Color.rgb(184, 198, 212), Color.rgb(58, 72, 98))
        val candidates = listOf(
            GalleryAnchorCandidate("linwan", "林晚", currentAnchorPath = image, isInImageCast = true),
            GalleryAnchorCandidate("guchen", "顾沉", currentAnchorPath = other, isInImageCast = true),
            GalleryAnchorCandidate("suxue", "苏雪", currentAnchorPath = null, isInImageCast = false)
        )
        themed(dark) {
            GalleryAnchorPickerDialog(
                imagePath = image,
                candidates = candidates,
                onPick = {},
                onDismiss = {}
            )
        }
        compose.onNodeWithTag("gallery-anchor-picker-title").assertIsDisplayed()
        compose.onNodeWithTag("gallery-anchor-picker-dialog").assertIsDisplayed()
        capture(name)
    }

    @Test fun preview01DetailAnchorLockedLight() = renderDetailAnchorLocked(false, "01_detail_anchor_locked_light")
    @Test fun preview01DetailAnchorLockedDark() = renderDetailAnchorLocked(true, "01_detail_anchor_locked_dark")
    @Test fun preview02DetailAnchorUnlockedLight() = renderDetailAnchorUnlocked(false, "02_detail_anchor_unlocked_light")
    @Test fun preview02DetailAnchorUnlockedDark() = renderDetailAnchorUnlocked(true, "02_detail_anchor_unlocked_dark")
    @Test fun preview03GalleryAnchorPickerLight() = renderGalleryAnchorPicker(false, "03_gallery_anchor_picker_light")
    @Test fun preview03GalleryAnchorPickerDark() = renderGalleryAnchorPicker(true, "03_gallery_anchor_picker_dark")

    companion object {
        private val TMP_DIR = File("build/tmp/ui-preview-v141-anchor")
        private val OUT_DIR = File("build/outputs/ui-preview/v141-character-anchor")

        @JvmStatic @AfterClass fun writeGalleryIndex() {
            val files = OUT_DIR.listFiles { f -> f.extension == "png" }?.sortedBy { it.name }.orEmpty()
            if (files.isEmpty()) return
            val cards = files.joinToString("\n") { f ->
                "<div class='card'><h3>${f.nameWithoutExtension}</h3><img src='${f.name}'/></div>"
            }
            File(OUT_DIR, "index.html").writeText(
                "<!doctype html><html><head><meta charset='utf-8'><title>v1.41 Character Anchor Preview</title>" +
                    "<style>body{font-family:system-ui;background:#f5f1e8;padding:24px}.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(300px,1fr));gap:18px}.card{background:#fff;border-radius:14px;padding:12px;box-shadow:0 2px 10px rgba(0,0,0,.06)}img{width:100%;border-radius:8px}</style>" +
                    "</head><body><h2>MoRead v1.41 Swarm Agent 1 · Character Visual Anchor Face-Lock</h2><div class='grid'>$cards</div></body></html>"
            )
        }
    }
}
