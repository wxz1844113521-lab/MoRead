package com.mozhi.reader.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.BookSourceType
import com.mozhi.reader.core.datastore.CompanionAutonomySettings
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.IllustrationPreGenSettings
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.StylePresetStore
import com.mozhi.reader.feature.bookdetail.BookAnnotationLimitsCard
import com.mozhi.reader.feature.bookdetail.BookDetailMoreToolsGroup
import com.mozhi.reader.feature.bookdetail.BookExportEntry
import com.mozhi.reader.feature.bookdetail.BookIllustrationPreGenCard
import com.mozhi.reader.feature.bookdetail.BookIllustrationPreGenUiState
import com.mozhi.reader.feature.bookdetail.DetailGlance
import com.mozhi.reader.feature.bookdetail.DetailHero
import com.mozhi.reader.feature.bookdetail.DetailTopBar
import com.mozhi.reader.feature.bookdetail.MoreBookDetailsEntry
import com.mozhi.reader.feature.bookdetail.NotesSection
import com.mozhi.reader.feature.bookdetail.ReadingAssetsEntry
import com.mozhi.reader.feature.illustrationv2.center.IllustrationCenterQueueContent
import com.mozhi.reader.feature.illustrationv2.center.StylePresetEditorContent
import com.mozhi.reader.feature.illustrationv2.center.StylePresetSchemeDefaults
import com.mozhi.reader.feature.illustrationv2.center.StylePresetSection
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

/**
 * Dual-theme offscreen visual previews for v1.40 secondary pages paper-ink cleanup:
 * - Style preset quiet grouped section
 * - Style preset streamlined editor sheet content
 * - Illustration queue tab with 3 clear stages (Drawing / Waiting / Failed)
 * - Compact Book Detail page with low-frequency tools folded into "More tools"
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V140SecondaryPagesUiPreviewTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val temporary = TemporaryFolder()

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

    private fun sampleDefaults() = StylePresetSchemeDefaults(
        model = "nai-diffusion-4-5-full",
        sampler = "k_euler_ancestral",
        steps = 28,
        scale = 5.5f,
        size = "832x1216"
    )

    private fun renderStylePresetSection(dark: Boolean) {
        val store = StylePresetStore(File(temporary.root, "style-presets-${if (dark) "dark" else "light"}.json"))
        themed(dark) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 20.dp)
            ) {
                StylePresetSection(
                    bookId = 7L,
                    store = store,
                    enabled = true,
                    currentDefaults = sampleDefaults(),
                    onStyleChanged = {}
                )
            }
        }
        compose.onNodeWithTag("center-style-preset-section").assertIsDisplayed()
        compose.onNodeWithTag("style-preset-row-builtin-ink-xianxia").assertIsDisplayed()
        capture(if (dark) "01_style_preset_section_dark" else "01_style_preset_section_light")
    }

    private fun renderStylePresetEditor(dark: Boolean) {
        val preset = StylePreset(
            id = "custom-preview",
            name = "宣纸雨夜",
            artistTags = "0.8::artist:wlop::, ink wash, paper texture, warm lantern light",
            negativeTags = "text, watermark, lowres",
            note = "适合古风夜色与人物特写",
            boundModel = "nai-diffusion-4-5-full",
            boundSteps = 28,
            boundScale = 5.5f,
            boundSampler = "k_euler_ancestral",
            boundSize = "832x1216"
        )
        themed(dark) {
            Surface(modifier = Modifier.fillMaxSize()) {
                StylePresetEditorContent(
                    initial = preset,
                    isNew = false,
                    busy = false,
                    failed = false,
                    currentDefaults = sampleDefaults(),
                    onDismiss = {},
                    onSave = {},
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp)
                )
            }
        }
        compose.onNodeWithTag("style-preset-sheet").assertIsDisplayed()
        compose.onNodeWithTag("style-preset-binding-toggle").assertIsDisplayed()
        capture(if (dark) "02_style_preset_editor_dark" else "02_style_preset_editor_light")
    }

    private fun renderQueueTab(dark: Boolean) {
        val mode = IllustrationAutomationMode.IMMERSIVE
        val tasks = listOf(
            IllustrationAutomationTask(
                id = "t-draw", bookId = 1L, chapterIndex = 5, sourceFingerprint = "fp1",
                mode = mode, origin = IllustrationAutomationTask.Origin.CURRENT,
                status = IllustrationAutomationTask.Status.GENERATING,
                generatedImages = 2, expectedImages = 4, createdAt = 1L, updatedAt = 6L
            ),
            IllustrationAutomationTask(
                id = "t-plan", bookId = 1L, chapterIndex = 6, sourceFingerprint = "fp2",
                mode = mode, origin = IllustrationAutomationTask.Origin.PREGENERATE,
                status = IllustrationAutomationTask.Status.ANALYZING,
                createdAt = 2L, updatedAt = 5L
            ),
            IllustrationAutomationTask(
                id = "t-wait", bookId = 1L, chapterIndex = 7, sourceFingerprint = "fp3",
                mode = mode, origin = IllustrationAutomationTask.Origin.PREGENERATE,
                status = IllustrationAutomationTask.Status.QUEUED,
                createdAt = 3L, updatedAt = 4L
            ),
            IllustrationAutomationTask(
                id = "t-fail", bookId = 1L, chapterIndex = 8, sourceFingerprint = "fp4",
                mode = mode, origin = IllustrationAutomationTask.Origin.PREGENERATE,
                status = IllustrationAutomationTask.Status.FAILED,
                error = "Request outcome is unknown; a retry will create another preserved session version",
                createdAt = 4L, updatedAt = 3L
            )
        )
        val titles = mapOf(
            5 to "第六章 · 仙人抚我顶",
            6 to "第七章 · 雨夜归人",
            7 to "第八章 · 山河故灯",
            8 to "第九章 · 大雪与小剑"
        )
        themed(dark) {
            IllustrationCenterQueueContent(
                tasks = tasks,
                chapterTitles = titles,
                onRetryAll = {},
                onStopAll = {},
                onRetryChapter = {},
                onCancelTask = {}
            )
        }
        compose.onNodeWithTag("queue-group-drawing").assertIsDisplayed()
        compose.onNodeWithTag("queue-group-waiting").assertIsDisplayed()
        compose.onNodeWithTag("queue-group-failed").assertIsDisplayed()
        capture(if (dark) "03_queue_three_sections_dark" else "03_queue_three_sections_light")
    }

    private fun renderBookDetailCompact(dark: Boolean) {
        val book = BookEntity(
            id = 1L,
            title = "雪夜长灯",
            author = "青墨",
            coverPath = null,
            epubPath = "",
            sourceType = BookSourceType.EPUB,
            importedAt = 1L,
            totalChapters = 48,
            lastReadChapterIndex = 11,
            lastReadAt = 1_700_000_000_000L
        )
        val preGenState = BookIllustrationPreGenUiState(
            bookId = 1L,
            bookTitle = book.title,
            totalChapters = 48,
            currentChapterIndex = 11,
            illustratedChapterCount = 14,
            settings = IllustrationPreGenSettings(chapterCount = 10, dailyImageLimit = 20),
            generatedToday = 6,
            isRunning = false
        )
        themed(dark) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    DetailTopBar(
                        onBack = {}, onEditInfo = {}, onChangeCover = {},
                        onPickGroup = {}, onPickTags = {}, groupName = "长篇", tagCount = 2,
                        onBookmarks = {}
                    )
                }
                item {
                    DetailHero(
                        book = book,
                        tags = listOf("东方幻想", "慢热"),
                        description = "寒雪落满檐下长街，少年提灯穿过十二座孤城，在旧书页间寻回失落的姓名。",
                        onEditReadState = {},
                        onListen = {},
                        onContinueReading = {},
                        onOpenStage = {},
                        onOpenVisualNovel = {},
                        progress = 0.28f,
                        chapterTitle = "第十二章 · 山河夜色"
                    )
                }
                item {
                    DetailGlance(
                        totalDurationMs = 15_300_000L,
                        readingDays = 12,
                        streakDays = 5,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }
                item {
                    ReadingAssetsEntry(
                        noteCount = 4,
                        annotationCount = 18,
                        illustrationCount = 26,
                        bookmarkCount = 7,
                        onNotes = {}, onAnnotations = {}, onGallery = {}, onBookmarks = {},
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }
                item {
                    BookIllustrationPreGenCard(
                        state = preGenState,
                        onOpenSheet = {}, onStop = {}, onResume = {}, onDismissNotice = {},
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }
                item {
                    BookDetailMoreToolsGroup(modifier = Modifier.padding(horizontal = 20.dp)) {
                        BookAnnotationLimitsCard(
                            autonomy = CompanionAutonomySettings(),
                            bookId = 1L,
                            onOpen = {}
                        )
                        NotesSection(notes = emptyList(), onNoteClick = {}, onShowAll = {}, onCreate = {})
                        MoreBookDetailsEntry(onClick = {})
                        BookExportEntry(onClick = {})
                    }
                }
            }
        }
        compose.onNodeWithTag("detail-more-tools-group").assertExists()
        capture(if (dark) "04_book_detail_compact_dark" else "04_book_detail_compact_light")
    }

    @Test fun preview01StylePresetSectionLight() = renderStylePresetSection(false)
    @Test fun preview01StylePresetSectionDark() = renderStylePresetSection(true)
    @Test fun preview02StylePresetEditorLight() = renderStylePresetEditor(false)
    @Test fun preview02StylePresetEditorDark() = renderStylePresetEditor(true)
    @Test fun preview03QueueThreeSectionsLight() = renderQueueTab(false)
    @Test fun preview03QueueThreeSectionsDark() = renderQueueTab(true)
    @Test fun preview04BookDetailCompactLight() = renderBookDetailCompact(false)
    @Test fun preview04BookDetailCompactDark() = renderBookDetailCompact(true)

    companion object {
        private val OUT_DIR = File("build/outputs/ui-preview/v140-secondary-ui")

        @JvmStatic @AfterClass fun writeGalleryIndex() {
            val files = OUT_DIR.listFiles { f -> f.extension == "png" }?.sortedBy { it.name }.orEmpty()
            if (files.isEmpty()) return
            val cards = files.joinToString("\n") { f ->
                "<div class='card'><h3>${f.nameWithoutExtension}</h3><img src='${f.name}'/></div>"
            }
            File(OUT_DIR, "index.html").writeText(
                "<!doctype html><html><head><meta charset='utf-8'><title>v1.40 Secondary Pages Paper-Ink Preview</title>" +
                    "<style>body{font-family:system-ui;background:#f5f1e8;padding:24px}.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(300px,1fr));gap:18px}.card{background:#fff;border-radius:14px;padding:12px;box-shadow:0 2px 10px rgba(0,0,0,.06)}img{width:100%;border-radius:8px}</style>" +
                    "</head><body><h2>MoRead v1.40 Swarm Agent 2 · Secondary Pages Paper-Ink Cleanup</h2><div class='grid'>$cards</div></body></html>",
                Charsets.UTF_8
            )
        }
    }
}
