package com.mozhi.reader.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.feature.illustrationv2.center.GalleryCard
import com.mozhi.reader.feature.reader.EntryChip
import com.mozhi.reader.feature.reader.SegChip
import com.mozhi.reader.feature.reader.StepButton
import com.mozhi.reader.feature.reader.TypographyBigCard
import com.mozhi.reader.feature.reader.TypographyChoiceRow
import com.mozhi.reader.feature.reader.TypographyEntryButton
import com.mozhi.reader.feature.reader.TypographyNavRow
import com.mozhi.reader.feature.reader.TypographySliderRow
import com.mozhi.reader.feature.reader.readerPalette
import com.mozhi.reader.core.datastore.ReaderTheme
import com.mozhi.reader.ui.components.MoReadBackdrop
import com.mozhi.reader.ui.theme.AppearanceSettings
import com.mozhi.reader.ui.theme.MoReadSpacing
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
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w1280dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LayoutSpecsTabletUiPreviewTest {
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

    private val sampleGallery = (1L..10L).map { idx ->
        IllustrationEntity(
            id = idx, bookId = 1, chapterIndex = (idx.toInt() - 1) / 2, charOffset = idx.toInt() * 100,
            displayName = "宽屏样图 #$idx", prompt = "gallery preview $idx",
            imagePath = "missing_$idx.png", castKeys = "[\"林晚\"]",
            favorite = idx % 3L == 1L, createdAt = idx * 1000L
        )
    }

    private fun renderTabletGallery(dark: Boolean, name: String) {
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT)) {
                CompositionLocalProvider(LocalMoReadWindowWidthDp provides 1280.dp) {
                    val tier = rememberMoReadWindowSizeTier()
                    val gutter = MoReadLayoutPolicy.gridGutterDp(tier).dp
                    val hPad = MoReadLayoutPolicy.contentHorizontalPaddingDp(tier).dp
                    MoReadBackdrop {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                            Column(Modifier.widthIn(max = MoReadLayoutPolicy.GalleryMaxWidthDp.dp).fillMaxSize()) {
                                Text(
                                    text = "智绘中心画廊 · Large 1280dp (${MoReadLayoutPolicy.galleryColumnCount(tier)} 列 / ${gutter.value.toInt()}dp 缝)",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = hPad, vertical = MoReadSpacing.section)
                                )
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(MoReadLayoutPolicy.galleryColumnCount(tier)),
                                    contentPadding = PaddingValues(horizontal = hPad, vertical = MoReadSpacing.l),
                                    horizontalArrangement = Arrangement.spacedBy(gutter),
                                    verticalArrangement = Arrangement.spacedBy(gutter),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    items(sampleGallery, key = { it.id }) { item ->
                                        GalleryCard(
                                            item = item, busy = false,
                                            chapterTitles = mapOf(0 to "第一章", 1 to "第二章", 2 to "第三章", 3 to "第四章", 4 to "第五章"),
                                            selectable = false, selected = false, isAnchor = item.id == 1L,
                                            onClick = {}, onSelectChange = {}, onToggleFavorite = {}
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        capture(name)
    }

    private fun renderDeclutteredTypography(dark: Boolean, name: String) {
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT)) {
                val palette = readerPalette(if (dark) ReaderTheme.DARK else ReaderTheme.PAPER, dark)
                MoReadBackdrop {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth().padding(MoReadSpacing.section),
                            verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)
                        ) {
                            TypographySliderRow("A-", "A+", "18", 0.55f, palette, {}) {
                                TypographyEntryButton("字体", palette) {}
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                                SegChip("标准", true, palette, Modifier.weight(1f)) {}
                                SegChip("紧凑", false, palette, Modifier.weight(1f)) {}
                                SegChip("舒展", false, palette, Modifier.weight(1f)) {}
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                                TypographyBigCard("纸墨 · 日间", palette, Modifier.weight(1f)) {}
                                TypographyBigCard("左右翻页", palette, Modifier.weight(1f)) {}
                            }
                            TypographyChoiceRow("单页阅读", "适合竖屏与聚焦长文", true, palette) {}
                            TypographyChoiceRow("双页对开", "宽屏自动展开双栏", false, palette) {}
                            TypographyNavRow("精细排版", "字距、行距与页边距", palette) {}
                            Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                                EntryChip(Icons.Outlined.Tune, "高级", palette) {}
                                StepButton("重置", palette, Modifier.weight(1f)) {}
                            }
                        }
                    }
                }
            }
        }
        capture(name)
    }

    @Test fun preview01TabletGalleryLargeLight() = renderTabletGallery(false, "01_tablet_gallery_large_light")
    @Test fun preview02TabletGalleryLargeDark() = renderTabletGallery(true, "02_tablet_gallery_large_dark")
    @Test fun preview03TypographyDeclutteredLight() = renderDeclutteredTypography(false, "03_typography_decluttered_light")
    @Test fun preview04TypographyDeclutteredDark() = renderDeclutteredTypography(true, "04_typography_decluttered_dark")

    companion object {
        private val OUT_DIR = File("build/outputs/ui-preview/layout-specs-tablet")

        @JvmStatic @AfterClass fun writeIndex() {
            val files = OUT_DIR.listFiles { f -> f.extension == "png" }?.sortedBy { it.name }.orEmpty()
            if (files.isEmpty()) return
            val cards = files.joinToString("\n") { f ->
                "<div class='card'><h3>${f.nameWithoutExtension}</h3><img src='${f.name}'/></div>"
            }
            File(OUT_DIR, "index.html").writeText(
                "<!doctype html><html><head><meta charset='utf-8'><title>Layout Specs Tablet Preview</title></head><body>$cards</body></html>"
            )
        }
    }
}
