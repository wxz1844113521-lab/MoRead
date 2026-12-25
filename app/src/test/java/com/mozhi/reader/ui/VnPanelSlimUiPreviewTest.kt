package com.mozhi.reader.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import com.mozhi.reader.ai.novel.CharacterWardrobeEntry
import com.mozhi.reader.ai.novel.CharacterWardrobeItem
import com.mozhi.reader.ai.novel.NovelMarkDirector
import com.mozhi.reader.ai.novel.NovelPendingOutfit
import com.mozhi.reader.ai.novel.NovelStageArtItem
import com.mozhi.reader.ai.novel.NovelStageArtState
import com.mozhi.reader.ai.novel.NovelStageRepository
import com.mozhi.reader.ai.novel.NovelStageStatus
import com.mozhi.reader.core.datastore.NovelArtMode
import com.mozhi.reader.core.datastore.NovelOutfitPolicy
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.core.speech.NarrationStyle
import com.mozhi.reader.feature.reader.novelvn.NovelVnUiState
import com.mozhi.reader.feature.reader.novelvn.VnCharacterWardrobeContent
import com.mozhi.reader.feature.reader.novelvn.VnControlSheet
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
class VnPanelSlimUiPreviewTest {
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

    private fun sampleWardrobe(): List<CharacterWardrobeEntry> = listOf(
        CharacterWardrobeEntry(
            characterKey = "c1",
            characterName = "林晚",
            isProtagonist = true,
            preferredChoice = "sig-crimson",
            items = listOf(
                CharacterWardrobeItem(StageSettings.BASE_OUTFIT_CHOICE, "c1", "林晚", 0, "white robe", "", isDrawn = true, isBase = true),
                CharacterWardrobeItem("sig-crimson", "c1", "林晚", 1, "crimson dress", "绯红暗纹长裙，领口镶金线", isDrawn = true, isPreferred = true),
                CharacterWardrobeItem("sig-rain", "c1", "林晚", 2, "rain cloak", "墨青雨披，襟角沾有微雨", isDrawn = false)
            )
        ),
        CharacterWardrobeEntry(
            characterKey = "c2",
            characterName = "沈砚",
            isProtagonist = false,
            items = listOf(
                CharacterWardrobeItem(StageSettings.BASE_OUTFIT_CHOICE, "c2", "沈砚", 0, "ink robe", "", isDrawn = true, isBase = true),
                CharacterWardrobeItem("sig-winter", "c2", "沈砚", 2, "winter fur", "玄色大氅，毛领沾着薄雪", isDrawn = false)
            )
        )
    )

    private fun sampleStatus(): NovelStageStatus = NovelStageStatus(
        chapterIndex = 2,
        status = NovelMarkDirector.STATUS_DONE,
        error = null,
        isCurrentRevision = true,
        cgIllustrationId = 10L,
        generatedArtCount = 8,
        missingArtCount = 2,
        updatedAt = 1L,
        working = false,
        cgStatus = NovelStageArtItem(NovelStageRepository.ASSET_CG, "雨夜檐下对望", NovelStageArtState.GENERATED, illustrationId = 10L, key = "2", defaultSize = "1216x832"),
        backgrounds = listOf(
            NovelStageArtItem(NovelStageRepository.ASSET_BACKGROUND, "青石长廊", NovelStageArtState.GENERATED, defaultSize = "1216x832"),
            NovelStageArtItem(NovelStageRepository.ASSET_BACKGROUND, "城南茶肆", NovelStageArtState.GENERATED, defaultSize = "1216x832"),
            NovelStageArtItem(NovelStageRepository.ASSET_BACKGROUND, "渡口雨棚", NovelStageArtState.FAILED, error = "超时，请重试", defaultSize = "1216x832"),
            NovelStageArtItem(NovelStageRepository.ASSET_BACKGROUND, "旧书阁二层", NovelStageArtState.GENERATED, defaultSize = "1216x832")
        ),
        sprites = listOf(
            NovelStageArtItem(NovelStageRepository.ASSET_SPRITE, "林晚", NovelStageArtState.GENERATED, defaultSize = "832x1216"),
            NovelStageArtItem(NovelStageRepository.ASSET_SPRITE, "沈砚", NovelStageArtState.GENERATED, defaultSize = "832x1216"),
            NovelStageArtItem(NovelStageRepository.ASSET_SPRITE, "陆青", NovelStageArtState.GENERATED, defaultSize = "832x1216"),
            NovelStageArtItem(NovelStageRepository.ASSET_SPRITE, "顾宁", NovelStageArtState.GENERATED, defaultSize = "832x1216"),
            NovelStageArtItem(NovelStageRepository.ASSET_SPRITE, "苏婉", NovelStageArtState.FAILED, error = "429 请求过于频繁", defaultSize = "832x1216")
        ),
        currentChapterOutfits = listOf(
            NovelPendingOutfit("c1", "林晚", 2, "rain cloak", "墨青雨披，襟角沾有微雨", "sig-rain")
        ),
        wardrobeCharacters = sampleWardrobe()
    )

    private fun renderPanel(dark: Boolean, expandSwitches: Boolean, name: String) {
        val state = NovelVnUiState(loading = false, bookTitle = "雪夜长灯", chapterIndex = 2, chapterTitle = "第三章 · 雨棚夜谈")
        val settings = StageSettings(
            novelBackgroundMode = NovelArtMode.VISUAL_NOVEL_ONLY,
            novelSpriteMode = NovelArtMode.VISUAL_NOVEL_ONLY,
            novelCg = true,
            novelMarking = true,
            novelOutfitPolicy = NovelOutfitPolicy.MANUAL
        )
        themed(dark) {
            VnControlSheet(
                state = state,
                settings = settings,
                status = sampleStatus(),
                billingSummary = "nai-diffusion-4-5-full · 832x1216 · 23步 · 实际费用未知，不能保证不扣费",
                onRefreshArt = {}, onRetrySingleArt = { _, _, _, _ -> }, onRetryFailedArt = {},
                onCancelArt = {}, onRetryMark = {}, onConfirmOutfit = {},
                onBackgroundModeChange = {}, onSpriteModeChange = {}, onCgChange = {},
                onMarkingChange = {}, onPregenerateChange = {}, onBatchMark = { _, _, _ -> },
                onStopBatch = {}, onOpenAiServices = {}, onOpenImageGenSettings = {},
                onPreviewImage = {}, onTypewriterChange = {}, onTypingSpeedChange = {},
                onAutoSpeedChange = {}, onFullscreenChange = {}, onMotionChange = {},
                onEnsembleChange = {}, onTextSizeChange = {}, onVoiceFollowChange = {},
                narrationStyle = NarrationStyle.THEATER, onNarrationStyleChange = {},
                ambientSummary = "微雨 · 25%", onOpenAmbient = {},
                onOutfitPolicyChange = {}, onSetPreferredOutfit = { _, _ -> },
                initiallySwitchesExpanded = expandSwitches
            )
        }
        capture(name)
    }

    private fun renderWardrobe(dark: Boolean, name: String) {
        themed(dark) {
            VnCharacterWardrobeContent(
                entries = sampleWardrobe(),
                handlingSignature = null,
                onDrawOutfit = {},
                onSelectPreferred = { _, _ -> },
                onPreviewImage = {}
            )
        }
        capture(name)
    }

    @Test fun preview01VnPanelWardrobeLight() = renderPanel(false, expandSwitches = false, "01_vn_panel_wardrobe_light")
    @Test fun preview01VnPanelWardrobeDark() = renderPanel(true, expandSwitches = false, "01_vn_panel_wardrobe_dark")
    @Test fun preview02VnSwitchesExpandedLight() = renderPanel(false, expandSwitches = true, "02_vn_switches_expanded_light")
    @Test fun preview02VnSwitchesExpandedDark() = renderPanel(true, expandSwitches = true, "02_vn_switches_expanded_dark")
    @Test fun preview03CharacterWardrobeLight() = renderWardrobe(false, "03_vn_character_wardrobe_light")
    @Test fun preview03CharacterWardrobeDark() = renderWardrobe(true, "03_vn_character_wardrobe_dark")

    companion object {
        private val OUT_DIR = File("build/outputs/ui-preview/v139-swarm-vn")

        @JvmStatic @AfterClass fun writeGalleryIndex() {
            val files = OUT_DIR.listFiles { f -> f.extension == "png" }?.sortedBy { it.name }.orEmpty()
            if (files.isEmpty()) return
            val cards = files.joinToString("\n") { f ->
                "<div class='card'><h3>${f.nameWithoutExtension}</h3><img src='${f.name}'/></div>"
            }
            File(OUT_DIR, "index.html").writeText(
                "<!doctype html><html><head><meta charset='utf-8'><title>VN Panel & Wardrobe Preview</title>" +
                    "<style>body{font-family:system-ui;background:#f4f1ea;padding:24px}.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(300px,1fr));gap:18px}.card{background:#fff;border-radius:14px;padding:12px;box-shadow:0 2px 10px rgba(0,0,0,.06)}img{width:100%;border-radius:8px}</style>" +
                    "</head><body><h2>MoRead VN Wardrobe & Policy · Light & Dark Preview</h2><div class='grid'>$cards</div></body></html>"
            )
        }
    }
}
