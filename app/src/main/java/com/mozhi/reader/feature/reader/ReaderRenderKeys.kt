package com.mozhi.reader.feature.reader
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.mozhi.reader.core.datastore.ReaderFont
import com.mozhi.reader.core.datastore.ReaderSettings
import com.mozhi.reader.feature.reader.render.SpreadGeometry

data class ReaderPageTurnRequest(
    val sequence: Int,
    val direction: PageTurnDirection,
    val focusTarget: Pair<Int, Int>? = null,
    val navigationGeneration: Int? = null,
    val sourceGeneration: Int? = null,
    val onFinished: ((ReaderTurnResult) -> Unit)? = null,
    val automatic: Boolean = false,
    val isValid: (() -> Boolean)? = null
)

/** Only inputs that affect typography/ink participate in the retained render cache. */
internal fun readerRenderStyleKey(
    settings: ReaderSettings,
    palette: ReaderPalette,
    density: Density,
    viewport: IntSize,
    statusBarPx: Float,
    navigationBarPx: Float,
    spread: SpreadGeometry? = null,
    bookTitle: String = ""
): ReaderRenderStyleKey {
    val environment = ReaderEnvironmentKey(
        fontScale = settings.fontScale,
        font = settings.font,
        customFontPath = settings.customFontPath,
        lineHeight = settings.lineHeight,
        publisherStyleMode = settings.publisherStyleMode,
        pageMarginsHash = listOf(
            settings.pageMarginLeft,
            settings.pageMarginRight,
            settings.pageMarginTop,
            settings.pageMarginBottom
        ).hashCode(),
        advancedTypographyHash = listOf(
            settings.fontWeight,
            settings.letterSpacingEm,
            settings.paragraphSpacingEm,
            settings.firstLineIndentEm,
            settings.titleScale,
            settings.titleTopSpacing,
            settings.titleBottomSpacing,
            settings.titleStyle,
            settings.imageLibrary,
            settings.textJustification,
            settings.showHeader,
            settings.showFooter,
            settings.headerMarginTop,
            settings.footerMarginBottom,
            // 页眉页脚的内容会改变页眉页脚是否占高度；书名只在用到时参与。
            settings.chromeLayout,
            settings.chromeLayout.hideClockWithStatusBar && !settings.immersiveReading,
            bookTitle.takeIf { settings.chromeLayout.slots.values.any { com.mozhi.reader.core.datastore.ReaderChromeItem.BOOK_TITLE in it } }
        ).hashCode(),
        syntaxHighlightEnabled = settings.syntaxHighlightEnabled,
        syntaxRulesHash = listOf(settings.syntaxHighlightRules, settings.englishBionicEnabled, settings.englishLearningEnabled,
            settings.wordAnnotationMode, settings.vocabulary.map { listOf(it.word, it.learned, it.gloss, it.phonetic) }).hashCode(),
        fontLibraryHash = settings.fontLibrary.hashCode(),
        width = viewport.width,
        height = viewport.height,
        spread = spread != null,
        leafWidth = spread?.leafWidth?.toInt() ?: viewport.width,
        columnWidth = spread?.leafWidth ?:
            with(density) { SpreadLayoutPolicy.singleColumnWidthDp(viewport.width / density.density).dp.toPx() },
        density = density.density,
        systemFontScale = density.fontScale,
        statusBarPx = statusBarPx,
        navigationBarPx = navigationBarPx
    )
    return ReaderRenderStyleKey(
        environment, palette, settings.backgroundImagePath, settings.backgroundImageOpacity,
        paperGrain = settings.activeCustomThemeId == null &&
            settings.theme == com.mozhi.reader.core.datastore.ReaderTheme.PAPER,
        preferReaderBackground = settings.backgroundImagePath != null || settings.activeCustomThemeId != null
    )
}

internal data class ReaderEnvironmentKey(
    val fontScale: Float,
    val font: ReaderFont,
    val customFontPath: String?,
    val lineHeight: Float,
    val publisherStyleMode: com.mozhi.reader.core.datastore.PublisherStyleMode,
    val pageMarginsHash: Int,
    val advancedTypographyHash: Int,
    val syntaxHighlightEnabled: Boolean,
    val syntaxRulesHash: Int,
    val fontLibraryHash: Int,
    val width: Int,
    val height: Int,
    val spread: Boolean,
    val leafWidth: Int,
    val columnWidth: Float,
    val density: Float,
    val systemFontScale: Float,
    val statusBarPx: Float,
    val navigationBarPx: Float
)

internal data class ReaderRenderStyleKey(
    val environment: ReaderEnvironmentKey,
    val palette: ReaderPalette,
    val backgroundImagePath: String?,
    val backgroundImageOpacity: Float,
    val paperGrain: Boolean,
    val preferReaderBackground: Boolean
)

internal const val SCROLL_LONG_PRESS_TIMEOUT_MS = 600L
internal const val MIN_FLING_VELOCITY = 320f
internal const val PAGE_STEP_FRACTION = 0.92f
