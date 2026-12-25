package com.mozhi.reader.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.feature.illustrationv2.center.GalleryAlbumFilter
import com.mozhi.reader.feature.illustrationv2.center.GalleryCard
import com.mozhi.reader.feature.illustrationv2.center.GalleryFilterState
import com.mozhi.reader.feature.illustrationv2.center.GalleryOrganizerFilterBar
import com.mozhi.reader.feature.illustrationv2.center.GalleryStaleCleanupBanner
import com.mozhi.reader.feature.illustrationv2.center.GalleryStaleCleanupDialog
import com.mozhi.reader.feature.illustrationv2.center.StaleGallerySummary
import com.mozhi.reader.feature.settings.PersonalConfigBackupCard
import com.mozhi.reader.feature.settings.PersonalConfigStatusUi
import com.mozhi.reader.feature.settings.PersonalConfigSummary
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V140GalleryAndBackupUiPreviewTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()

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

    private val sampleItems = listOf(
        IllustrationEntity(
            id = 1, bookId = 1, chapterIndex = 0, charOffset = 100,
            displayName = "檐下暖灯", prompt = "silver hair lantern",
            imagePath = "missing_1.png", castKeys = "[\"林晚\"]",
            favorite = true, createdAt = 4000L
        ),
        IllustrationEntity(
            id = 2, bookId = 1, chapterIndex = 0, charOffset = 100,
            displayName = "旧稿 v1", prompt = "draft v1",
            imagePath = "missing_2.png", castKeys = "[\"林晚\"]",
            favorite = false, createdAt = 1000L
        ),
        IllustrationEntity(
            id = 3, bookId = 1, chapterIndex = 1, charOffset = 220,
            displayName = "江畔逢雪", prompt = "snow river bridge",
            imagePath = "missing_3.png", castKeys = "[\"林晚\",\"顾沉\"]",
            favorite = false, createdAt = 3000L
        ),
        IllustrationEntity(
            id = 4, bookId = 1, chapterIndex = 2, charOffset = 80,
            displayName = "旧稿 v2", prompt = "draft v2",
            imagePath = "missing_4.png", castKeys = "[\"顾沉\"]",
            favorite = true, createdAt = 2000L
        )
    )

    private val staleSummary = StaleGallerySummary(
        candidates = listOf(sampleItems[1]),
        estimatedBytes = 4_404_019L,
        protectedActiveCount = 3,
        protectedFavoriteCount = 2
    )

    private val sampleSummary = PersonalConfigSummary(
        styleCount = 4,
        tweakTagCount = 6,
        characterCardCount = 12,
        storyLookCount = 8,
        voiceCount = 18,
        imagePresetCount = 3,
        hasTtsPrefs = true
    )

    private fun renderGalleryOrganizer(dark: Boolean, name: String) {
        val titles = mapOf(0 to "第一章 雪夜", 1 to "第二章 长廊", 2 to "第三章 归舟")
        themed(dark) {
            Column(Modifier.fillMaxSize().padding(top = 16.dp)) {
                Text(
                    text = app.getString(R.string.v140_gallery_filter_favorites_count, 2),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
                GalleryOrganizerFilterBar(
                    filter = GalleryFilterState(album = GalleryAlbumFilter.ALL, chapterIndex = null, castKey = null),
                    chapters = listOf(0, 1, 2),
                    casts = listOf("林晚", "顾沉"),
                    chapterTitles = titles,
                    favoriteCount = 2,
                    onFilterChange = {},
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
                GalleryStaleCleanupBanner(
                    summary = staleSummary,
                    onRequestClean = {},
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth().weight(1f)
                ) {
                    items(sampleItems, key = { it.id }) { item ->
                        GalleryCard(item = item, busy = false, chapterTitles = titles, onClick = {})
                    }
                }
            }
        }
        compose.onNodeWithTag("gallery-organizer-filter-bar").assertIsDisplayed()
        compose.onNodeWithTag("gallery-stale-cleanup-banner").assertIsDisplayed()
        capture(name)
    }

    private fun renderGalleryCleanupDialog(dark: Boolean, name: String) {
        themed(dark) {
            GalleryStaleCleanupDialog(summary = staleSummary, onConfirm = {}, onDismiss = {})
        }
        compose.onNodeWithTag("gallery-stale-dialog-title").assertIsDisplayed()
        compose.onNodeWithTag("gallery-stale-dialog-confirm").assertIsDisplayed()
        capture(name)
    }

    private fun renderPersonalConfigCard(dark: Boolean, includeSecrets: Boolean, name: String) {
        themed(dark) {
            Column(
                modifier = Modifier.fillMaxSize().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = app.getString(R.string.v140_config_card_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Medium
                )
                PersonalConfigBackupCard(
                    enabled = true,
                    includeSecrets = includeSecrets,
                    localSummary = sampleSummary,
                    status = if (includeSecrets) null else PersonalConfigStatusUi(
                        message = app.getString(R.string.v140_config_status_exported_safe),
                        isError = false
                    ),
                    onIncludeSecretsChange = {},
                    onExport = {},
                    onShare = {},
                    onImport = {}
                )
            }
        }
        compose.onNodeWithTag("personal-config-card").assertIsDisplayed()
        compose.onNodeWithTag("personal-config-include-secrets-switch").assertIsDisplayed()
        capture(name)
    }

    @Test fun preview01GalleryOrganizerLight() = renderGalleryOrganizer(false, "01_gallery_organizer_light")
    @Test fun preview01GalleryOrganizerDark() = renderGalleryOrganizer(true, "01_gallery_organizer_dark")
    @Test fun preview02CleanupDialogLight() = renderGalleryCleanupDialog(false, "02_cleanup_dialog_light")
    @Test fun preview02CleanupDialogDark() = renderGalleryCleanupDialog(true, "02_cleanup_dialog_dark")
    @Test fun preview03ConfigCardSafeLight() = renderPersonalConfigCard(false, false, "03_config_card_safe_light")
    @Test fun preview03ConfigCardSafeDark() = renderPersonalConfigCard(true, false, "03_config_card_safe_dark")
    @Test fun preview04ConfigCardKeysLight() = renderPersonalConfigCard(false, true, "04_config_card_keys_light")
    @Test fun preview04ConfigCardKeysDark() = renderPersonalConfigCard(true, true, "04_config_card_keys_dark")

    companion object {
        private val OUT_DIR = File("build/outputs/ui-preview/v140-gallery-backup")

        @JvmStatic @AfterClass fun writeGalleryIndex() {
            val files = OUT_DIR.listFiles { f -> f.extension == "png" }?.sortedBy { it.name }.orEmpty()
            if (files.isEmpty()) return
            val cards = files.joinToString("\n") { f ->
                "<div class='card'><h3>${f.nameWithoutExtension}</h3><img src='${f.name}'/></div>"
            }
            File(OUT_DIR, "index.html").writeText(
                "<!doctype html><html><head><meta charset='utf-8'><title>v1.40 Gallery &amp; Backup Preview</title>" +
                    "<style>body{font-family:system-ui;background:#f5f1e8;padding:24px}.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(300px,1fr));gap:18px}.card{background:#fff;border-radius:14px;padding:12px;box-shadow:0 2px 10px rgba(0,0,0,.06)}img{width:100%;border-radius:8px}</style>" +
                    "</head><body><h2>MoRead v1.40 Swarm Agent 3 · Gallery Organizer &amp; Personal Config Backup</h2><div class='grid'>$cards</div></body></html>"
            )
        }
    }
}
