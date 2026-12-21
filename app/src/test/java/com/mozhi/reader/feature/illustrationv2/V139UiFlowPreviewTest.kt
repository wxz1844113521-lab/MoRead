package com.mozhi.reader.feature.illustrationv2

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.inspector.WindowInspector
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.core.datastore.ReaderTheme
import com.mozhi.reader.core.director.DirectorPresetFile
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.media.UncensoredPromptSettings
import com.mozhi.reader.feature.illustrationv2.center.CharacterQuickEditContent
import com.mozhi.reader.feature.illustrationv2.center.CharacterQuickEditDraft
import com.mozhi.reader.feature.illustrationv2.center.IllustrationRecipeBarState
import com.mozhi.reader.feature.illustrationv2.center.IllustrationStoryboardFeed
import com.mozhi.reader.feature.illustrationv2.center.StoryboardCharacterPill
import com.mozhi.reader.feature.illustrationv2.center.StoryboardPrimaryAction
import com.mozhi.reader.feature.illustrationv2.center.StoryboardPrimaryActionKind
import com.mozhi.reader.feature.reader.QuickPanelShotItem
import com.mozhi.reader.feature.reader.QuickPanelShotStatus
import com.mozhi.reader.feature.reader.ReaderIllustrationQuickPanelContent
import com.mozhi.reader.feature.reader.ReaderIllustrationStatusStripHost
import com.mozhi.reader.feature.reader.ReaderSelectionDirectContent
import com.mozhi.reader.feature.reader.SelectionDirectCharacterChip
import com.mozhi.reader.feature.reader.SelectionDirectSheetState
import com.mozhi.reader.feature.reader.readerPalette
import com.mozhi.reader.feature.reader.render.ReaderPageStyle
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.feature.settings.ImageGenGlobalState
import com.mozhi.reader.feature.settings.ImageGenPromptModelSection
import com.mozhi.reader.feature.settings.ImageGenSettingsContent
import com.mozhi.reader.feature.settings.PromptModelOption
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
class V139UiFlowPreviewTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private fun writePreviewThumb(name: String, top: Int, bottom: Int, accent: Int): String {
        val w = 160; val h = 210
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), top, bottom, Shader.TileMode.CLAMP)
        })
        c.drawCircle(w * 0.62f, h * 0.34f, 28f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent })
        c.drawRect(0f, h * 0.72f, w.toFloat(), h.toFloat(), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x331E1C18 })
        return File(tmp.root, "$name.png").also { out ->
            out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }; bmp.recycle()
        }.absolutePath
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        Thread.sleep(220)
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

    private fun recipeFixture(isNsfw: Boolean = false) = IllustrationRecipeBarState(
        isStPresetMode = true,
        styleName = "日式轻小说柔光",
        schemeName = "NovelAI4.5",
        characterCount = 2,
        uncensoredModelName = if (isNsfw) "grok-3-uncensored" else null,
        showUncensoredChip = isNsfw
    )

    private fun renderSelectionDirect(dark: Boolean, nsfw: Boolean, fileBase: String) {
        val state = SelectionDirectSheetState(
            excerpt = "雨点细密地敲打在窗棂上，屋内只有一盏暖黄色的床头灯亮着。纱雾低下头，银白发丝滑过微微泛红的脸颊，手指轻轻拽住了姬七的衣袖。",
            recipe = recipeFixture(isNsfw = nsfw), isNsfw = nsfw,
            uncensoredModelName = "grok-3-uncensored", autoSwitchedSchemeName = if (nsfw) "NovelAI4.5" else null,
            promptModelLabel = if (nsfw) "无审查专线 · grok-3-uncensored" else "主力中转 · gpt-4.1-mini",
            characters = listOf(
                SelectionDirectCharacterChip("sagiri", "纱雾", selected = true, wardrobeStripped = nsfw),
                SelectionDirectCharacterChip("hime7", "姬七", selected = true, wardrobeStripped = nsfw)
            ),
            draftExpanded = nsfw,
            draftPositive = "1girl, 1boy, intimate, warm bedside lamp, silver hair, blue eyes, blush, holding sleeve, soft rain window, cinematic lighting",
            draftNegative = "lowres, worst quality, bad anatomy, bad hands, extra digits, watermark",
            draftCharacterPrompts = listOf("1girl, silver hair, blue eyes, blush", "1boy, black short hair, dark eyes")
        )
        themed(dark) {
            val palette = readerPalette(if (dark) ReaderTheme.DARK else ReaderTheme.PAPER, dark)
            Box(Modifier.fillMaxSize().background(palette.background)) {
                Surface(
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    color = palette.glassStrong,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                ) {
                    ReaderSelectionDirectContent(state = state, palette = palette)
                }
            }
        }
        capture(if (dark) "$fileBase-dark" else "$fileBase-light")
    }

    private fun renderQuickPanel(dark: Boolean) {
        val thumb1 = writePreviewThumb("qp-1", 0xFF3E3530.toInt(), 0xFFDCC3A1.toInt(), 0x99FFF3D6.toInt())
        val thumb2 = writePreviewThumb("qp-2", 0xFF283445.toInt(), 0xFF8AA1B8.toInt(), 0x88FFE6B3.toInt())
        val shots = listOf(
            QuickPanelShotItem("s1", 0, QuickPanelShotStatus.ADOPTED, "雨檐下纱雾回望玄关暖灯，银发微湿", imagePath = thumb1),
            QuickPanelShotItem("s2", 1, QuickPanelShotStatus.CANDIDATE, "床头灯柔光映着攥紧衣角的指尖", imagePath = thumb2),
            QuickPanelShotItem("s3", 2, QuickPanelShotStatus.FAILED, "雨夜长街远景与湿润青石倒影", error = "HTTP 502 上游网关超时"),
            QuickPanelShotItem("s4", 3, QuickPanelShotStatus.PLANNED, "推开画室门后的午后窗台速写本")
        )
        themed(dark) {
            val palette = readerPalette(if (dark) ReaderTheme.DARK else ReaderTheme.PAPER, dark)
            Box(Modifier.fillMaxSize().background(palette.background)) {
                Surface(
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    color = palette.glassStrong,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                ) {
                    ReaderIllustrationQuickPanelContent(
                        chapterTitle = "第13章 不要走",
                        artEmbedded = true,
                        policy = IllustrationAutomationPolicy(
                            mode = IllustrationAutomationMode.IMMERSIVE,
                            preGenerateChapters = 3,
                            immersiveAuthorized = true
                        ),
                        stylePresets = listOf(StylePreset("anime", "日式轻小说柔光"), StylePreset("ink", "修仙水墨国风")),
                        activeStyleId = "anime",
                        palette = palette,
                        recipeState = recipeFixture(isNsfw = false),
                        liveShots = shots,
                        maxShotsPerChapter = 4
                    )
                }
            }
        }
        capture(if (dark) "03-reader-quick-panel-live-dark" else "03-reader-quick-panel-live-light")
    }

    private fun renderInlinePlaceholder(dark: Boolean) {
        val errColor = Color(0xFFB53B2C)
        themed(dark) {
            val palette = readerPalette(if (dark) ReaderTheme.DARK else ReaderTheme.PAPER, dark)
            val accent = palette.accent
            Column(
                Modifier.fillMaxSize().background(palette.background).padding(horizontal = 22.dp, vertical = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("第13章 不要走", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = palette.onBackground)
                Text("　　姬七停在门廊暖黄的灯光下，看着妹妹低头抿紧了唇。", fontSize = 17.sp, lineHeight = 28.sp, color = palette.onBackground)
                // Adopted illustration card
                Surface(shape = RoundedCornerShape(14.dp), color = palette.onBackground.copy(alpha = 0.05f), modifier = Modifier.fillMaxWidth()) {
                    Column {
                        Box(
                            Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
                                .background(Brush.linearGradient(listOf(Color(0xFF3E3530), Color(0xFF8C6B4A), Color(0xFFDCC3A1)))),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Outlined.Image, null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(36.dp))
                        }
                        Text("AI 配图 · 已自动嵌入", style = MaterialTheme.typography.labelSmall, color = palette.muted, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                    }
                }
                Text("　　“…………不要。”她终于抬头，眼里泛着尚未落下的水光。", fontSize = 17.sp, lineHeight = 28.sp, color = palette.onBackground)
                // Drawing inline placeholder
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = accent.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.28f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = accent)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("AI 配图绘制中…", style = MaterialTheme.typography.labelLarge, color = accent, fontWeight = FontWeight.SemiBold)
                            Text("正在后台流式出图，完成后原地显现", style = MaterialTheme.typography.labelSmall, color = palette.muted)
                        }
                    }
                }
                Text("　　窗外雨声渐密，远处的路灯在青石板上晕开暖光。", fontSize = 17.sp, lineHeight = 28.sp, color = palette.onBackground)
                // Failed inline placeholder
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = errColor.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, errColor.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.ErrorOutline, null, tint = errColor, modifier = Modifier.size(22.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("配图失败 · 点击重试", style = MaterialTheme.typography.labelLarge, color = errColor, fontWeight = FontWeight.SemiBold)
                            Text("HTTP 502 上游网关超时 · 可在配图抽屉切换内置多镜", style = MaterialTheme.typography.labelSmall, color = palette.muted)
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("2 / 8 页", style = MaterialTheme.typography.labelSmall, color = palette.muted)
                    Text("24.5% · 20:14", style = MaterialTheme.typography.labelSmall, color = palette.muted)
                }
            }
        }
        capture(if (dark) "04-reader-inline-placeholder-dark" else "04-reader-inline-placeholder-light")
    }

    private fun renderStudioFeed(dark: Boolean) {
        val cand1 = writePreviewThumb("st-c1", 0xFF3E3530.toInt(), 0xFFC79B71.toInt(), 0xBBFFF0CC.toInt())
        val cand2 = writePreviewThumb("st-c2", 0xFF253244.toInt(), 0xFF7D92AC.toInt(), 0xAAFFE2A8.toInt())
        val shots = listOf(
            IllustrationShotUi(
                id = "s1", title = "镜头 1 · 玄关雨夜", anchorLabel = "第13章 · 120-210",
                description = "雨夜玄关，姬七站在门廊下温柔安慰低头哭泣的纱雾。",
                status = ShotStatus.ADOPTED, positive = "1girl, 1boy, rainy doorway, warm ceiling lamp, soft anime lighting",
                versions = listOf(IllustrationVersionUi("v1", "v1", localImagePath = cand1, assetAvailable = true, adopted = true)),
                selectedVersionId = "v1"
            ),
            IllustrationShotUi(
                id = "s2", title = "镜头 2 · 攥紧衣角", anchorLabel = "第13章 · 260-340",
                description = "特写：纱雾双手捂住胸口，眼底泛起泪光，银白发丝滑落颊侧。",
                status = ShotStatus.CANDIDATE, positive = "1girl, silver hair, blue eyes, close-up, teardrop, holding chest",
                versions = listOf(IllustrationVersionUi("v2", "v1", localImagePath = cand1, assetAvailable = true)),
                selectedVersionId = "v2",
                candidates = listOf(
                    IllustrationCandidateUi("v2", 0, "候选 1", localImagePath = cand1, selected = true, assetAvailable = true),
                    IllustrationCandidateUi("v2", 1, "候选 2", localImagePath = cand2, selected = false, assetAvailable = true)
                )
            ),
            IllustrationShotUi(
                id = "s3", title = "镜头 3 · 窗边远景", anchorLabel = "第13章 · 420-510",
                description = "窗外雨雾弥漫，米白窗帘轻晃，书桌上摊开速写本。",
                status = ShotStatus.FAILED,
                notices = listOf(IllustrationNotice("HTTP 502 上游网关超时，点击重试可保留其他已完成镜头"))
            )
        )
        val cast = listOf(
            StoryboardCharacterPill("sagiri", "纱雾", "银白长发，蓝眸，纤细", "silver hair, blue eyes, white dress", "white dress", locked = true),
            StoryboardCharacterPill("hime7", "姬七", "黑短发，神情温柔", "black hair, dark eyes, casual shirt", "casual shirt", locked = false)
        )
        themed(dark) {
            IllustrationStoryboardFeed(
                recipe = recipeFixture(isNsfw = false),
                characters = cast,
                shots = shots,
                running = false,
                primaryAction = StoryboardPrimaryAction(StoryboardPrimaryActionKind.ADOPT_ALL, count = 1)
            )
        }
        capture(if (dark) "05-studio-storyboard-feed-dark" else "05-studio-storyboard-feed-light")
    }

    private fun renderCharacterQuickEdit(dark: Boolean) {
        val draft = CharacterQuickEditDraft(
            characterKey = "sagiri",
            name = "纱雾",
            appearanceZh = "银白色长发，蓝宝石般的眼瞳，身材娇小纤细，白皙肌肤，常带害羞神情",
            tagsEn = "1girl, silver hair, long hair, blue eyes, petite, pale skin, white dress, pink hoodie, knee-high socks",
            outfit = "pink hoodie, white dress",
            locked = true
        )
        themed(dark) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                Surface(
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                ) {
                    CharacterQuickEditContent(draft = draft, onDismiss = {}, onSave = {})
                }
            }
        }
        capture(if (dark) "06-studio-character-quick-edit-dark" else "06-studio-character-quick-edit-light")
    }

    private fun renderSettingsUncensored(dark: Boolean) {
        val directorFile = DirectorPresetFile(
            presets = listOf(
                DirectorPreset("tag", "Tag 词组风格", DirectorModelType.TAG, "Danbooru tags", builtIn = true),
                DirectorPreset("nsfw-pro", "成人向细腻光影导演", DirectorModelType.TAG, "Rich NSFW scene")
            ),
            activePresetId = "tag"
        )
        val uncensored = UncensoredPromptSettings(
            uncensoredProviderId = 2L,
            uncensoredModelName = "grok-3-uncensored",
            autoFallbackOnContentFilter = true,
            nsfwDirectorPresetId = "nsfw-pro"
        )
        val models = listOf(
            PromptModelOption(1L, "主力中转站", "gpt-4.1-mini"),
            PromptModelOption(2L, "无审查专线", "grok-3-uncensored")
        )
        themed(dark) {
            ImageGenSettingsContent(
                global = ImageGenGlobalState(
                    loaded = true,
                    configuredPolicy = IllustrationAutomationPolicy(mode = IllustrationAutomationMode.IMMERSIVE, preGenerateChapters = 3, immersiveAuthorized = true),
                    directorFile = directorFile,
                    imageConcurrency = 2,
                    maxShotsPerChapter = 4
                ),
                loaded = true,
                onBack = {},
                apiSection = {},
                onAnalysisEnabled = {},
                schemeSummary = "NovelAI4.5 · nai-diffusion-4-5-full · 832x1216",
                promptModelSection = {
                    ImageGenPromptModelSection(
                        regularModelLabel = "主力中转站 · gpt-4.1-mini",
                        uncensoredSettings = uncensored,
                        availableModels = models,
                        directorFile = directorFile,
                        onSelectUncensoredModel = { _, _ -> },
                        onToggleAutoFallback = {},
                        onSelectNsfwDirectorPreset = {}
                    )
                }
            )
        }
        capture(if (dark) "07-settings-uncensored-model-dark" else "07-settings-uncensored-model-light")
    }

    @Test fun render01SelectionDirectSfwLight() = renderSelectionDirect(false, false, "01-selection-direct-sfw")
    @Test fun render01SelectionDirectSfwDark() = renderSelectionDirect(true, false, "01-selection-direct-sfw")
    @Test fun render02SelectionDirectNsfwLight() = renderSelectionDirect(false, true, "02-selection-direct-nsfw-edit")
    @Test fun render02SelectionDirectNsfwDark() = renderSelectionDirect(true, true, "02-selection-direct-nsfw-edit")
    @Test fun render03ReaderQuickPanelLight() = renderQuickPanel(false)
    @Test fun render03ReaderQuickPanelDark() = renderQuickPanel(true)
    @Test fun render04ReaderInlinePlaceholderLight() = renderInlinePlaceholder(false)
    @Test fun render04ReaderInlinePlaceholderDark() = renderInlinePlaceholder(true)
    @Test fun render05StudioStoryboardFeedLight() = renderStudioFeed(false)
    @Test fun render05StudioStoryboardFeedDark() = renderStudioFeed(true)
    @Test fun render06CharacterQuickEditLight() = renderCharacterQuickEdit(false)
    @Test fun render06CharacterQuickEditDark() = renderCharacterQuickEdit(true)
    @Test fun render07SettingsUncensoredLight() = renderSettingsUncensored(false)
    private fun renderReaderTopStrip(dark: Boolean) {
        val m = IllustrationAutomationMode.IMMERSIVE
        val o = IllustrationAutomationTask.Origin.PREGENERATE
        val tasks = listOf(
            IllustrationAutomationTask("t1", 1L, 12, "fp", m, IllustrationAutomationTask.Origin.CURRENT,
                IllustrationAutomationTask.Status.GENERATING, generatedImages = 2, expectedImages = 4, createdAt = 1L, updatedAt = 2L),
            IllustrationAutomationTask("t2", 1L, 13, "fp2", m, o, IllustrationAutomationTask.Status.QUEUED, createdAt = 2L, updatedAt = 2L),
            IllustrationAutomationTask("t3", 1L, 14, "fp3", m, o, IllustrationAutomationTask.Status.QUEUED, createdAt = 3L, updatedAt = 3L)
        )
        themed(dark) {
            val palette = readerPalette(if (dark) ReaderTheme.DARK else ReaderTheme.PAPER, dark)
            Box(Modifier.fillMaxSize().background(palette.background)) {
                Column(Modifier.fillMaxSize().padding(horizontal = 22.dp)) {
                    Text("第13章 不要走", fontSize = ReaderPageStyle.TIP_SP.sp, color = palette.muted,
                        modifier = Modifier.padding(top = ReaderPageStyle.HEADER_PADDING_DP.dp, bottom = 6.dp))
                    Text("　　雨点细密地敲打在窗棂上，屋内只有一盏暖黄色的床头灯亮着。纱雾低下头，银白发丝滑过微微泛红的脸颊。",
                        fontSize = 18.sp, lineHeight = 30.sp, color = palette.onBackground)
                    Spacer(Modifier.height(14.dp))
                    Text("　　姬七停在门廊下，看着妹妹低头抿紧了唇，声音比平时放得更轻。",
                        fontSize = 18.sp, lineHeight = 30.sp, color = palette.onBackground)
                }
                ReaderIllustrationStatusStripHost(tasks, 12, true, palette, false, {}, {}, {})
            }
        }
        capture(if (dark) "08-reader-top-strip-slim-dark" else "08-reader-top-strip-slim-light")
    }

    @Test fun render07SettingsUncensoredDark() = renderSettingsUncensored(true)
    @Test fun render08ReaderTopStripLight() = renderReaderTopStrip(false)
    @Test fun render08ReaderTopStripDark() = renderReaderTopStrip(true)
    companion object {
        private val OUT_DIR = File("build/outputs/ui-preview/v139")
        private val SCREENS = listOf(
            "01-selection-direct-sfw" to "01 · 阅读页「选段直出卡」常规态",
            "02-selection-direct-nsfw-edit" to "02 · 阅读页「选段直出卡」NSFW + 提示词编辑态",
            "03-reader-quick-panel-live" to "03 · 阅读页「精简配图抽屉」实时分镜列表与镜头上限",
            "04-reader-inline-placeholder" to "04 · 阅读页正文内联占位与插图混排",
            "05-studio-storyboard-feed" to "05 · 智绘工作台「单页分镜卡片流」",
            "06-studio-character-quick-edit" to "06 · 角色胶囊「原地微调外貌/服装」抽屉",
            "07-settings-uncensored-model" to "07 · 生图设置「生图速度与数量 + 无审查模型」",
            "08-reader-top-strip-slim" to "08 · 阅读页「纤细页眉状态胶囊」无遮挡效果"
        )
        @JvmStatic @AfterClass fun writeHtmlGallery() {
            OUT_DIR.mkdirs()
            val cards = SCREENS.joinToString("\n") { (base, title) ->
                """<section class="screen-card"><h2>$title</h2><div class="pair">""" +
                    """<figure class="shot light"><figcaption>日间 · 纸墨</figcaption><img src="$base-light.png" onclick="openBox(this.src)" /></figure>""" +
                    """<figure class="shot dark"><figcaption>夜间 · 墨砚</figcaption><img src="$base-dark.png" onclick="openBox(this.src)" /></figure>""" +
                    """</div></section>"""
            }
            val html = """<!DOCTYPE html><html lang="zh-CN"><head><meta charset="UTF-8"/><meta name="viewport" content="width=device-width,initial-scale=1"/>
<title>MoRead v1.39 UI 真渲染画廊</title><style>
:root{--bg:#f6f2ea;--card:#fffdf8;--ink:#1e1c18;--muted:#6f6a60;--border:rgba(30,28,24,.12);--accent:#8c3b2b}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--ink);font-family:-apple-system,"PingFang SC","Noto Sans CJK SC",sans-serif}
header{position:sticky;top:0;z-index:10;background:rgba(246,242,234,.92);backdrop-filter:blur(10px);border-bottom:1px solid var(--border);padding:14px 24px;display:flex;justify-content:space-between;align-items:center}
h1{margin:0;font-size:18px}.seg button{border:1px solid var(--border);background:var(--card);padding:6px 14px;border-radius:999px;cursor:pointer;margin-left:6px}.seg button.active{background:var(--ink);color:#fff}
main{max-width:1200px;margin:24px auto;padding:0 20px 60px;display:flex;flex-direction:column;gap:22px}
.screen-card{background:var(--card);border:1px solid var(--border);border-radius:20px;padding:18px 20px}
.screen-card h2{margin:0 0 12px;font-size:15px}.pair{display:grid;grid-template-columns:repeat(auto-fit,minmax(280px,1fr));gap:16px}
figure{margin:0}figcaption{font-size:12px;color:var(--muted);margin-bottom:6px}
img{width:100%;max-width:393px;border-radius:18px;border:1px solid var(--border);cursor:zoom-in;display:block}
body.only-light .dark,body.only-dark .light{display:none}
#box{position:fixed;inset:0;background:rgba(0,0,0,.85);display:none;align-items:center;justify-content:center;z-index:99;padding:20px}
#box img{max-height:94vh;max-width:94vw;width:auto;cursor:zoom-out;border-radius:12px}
</style></head><body>
<header><div><h1>MoRead v1.39 文生图全流程重构 · 真渲染画廊</h1></div>
<div class="seg"><button class="active" onclick="mode('',this)">双主题对照</button><button onclick="mode('only-light',this)">仅日间</button><button onclick="mode('only-dark',this)">仅夜间</button></div></header>
<main>$cards</main><div id="box" onclick="this.style.display='none'"><img id="boxImg"/></div>
<script>function mode(c,b){document.body.className=c;document.querySelectorAll('.seg button').forEach(x=>x.classList.remove('active'));b.classList.add('active')}function openBox(s){boxImg.src=s;box.style.display='flex'}</script>
</body></html>"""
            File(OUT_DIR, "index.html").writeText(html, Charsets.UTF_8)
        }
    }
}
