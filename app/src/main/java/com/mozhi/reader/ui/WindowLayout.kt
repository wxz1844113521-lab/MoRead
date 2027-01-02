package com.mozhi.reader.ui

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp

/** Window constraints, not physical device type: split-screen follows the same rules. */
enum class MoReadWindowWidth { COMPACT, MEDIUM, EXPANDED }

/** Material Design 3 five-tier width classes for large tablets and desktop windows. */
enum class MoReadWindowSizeTier { COMPACT, MEDIUM, EXPANDED, LARGE, EXTRA_LARGE }

object MoReadLayoutPolicy {
    const val MediumWidthDp = 600f
    const val ExpandedWidthDp = 840f
    const val LargeWidthDp = 1200f
    const val ExtraLargeWidthDp = 1600f
    const val LibraryMaxWidthDp = 1040f
    const val FormMaxWidthDp = 720f
    const val SheetMaxWidthDp = 640f
    const val StatsMaxWidthDp = 1360f
    const val GalleryMaxWidthDp = 1440f
    const val NavigationRailWidthDp = 96f
    const val TabletSidebarWidthDp = 224f
    const val CompanionPaneWidthDp = 400f
    const val MinReaderPaneWidthDp = 720f

    fun windowWidth(widthDp: Float): MoReadWindowWidth = when {
        widthDp >= ExpandedWidthDp -> MoReadWindowWidth.EXPANDED
        widthDp >= MediumWidthDp -> MoReadWindowWidth.MEDIUM
        else -> MoReadWindowWidth.COMPACT
    }

    fun windowSizeTier(widthDp: Float): MoReadWindowSizeTier = when {
        widthDp >= ExtraLargeWidthDp -> MoReadWindowSizeTier.EXTRA_LARGE
        widthDp >= LargeWidthDp -> MoReadWindowSizeTier.LARGE
        widthDp >= ExpandedWidthDp -> MoReadWindowSizeTier.EXPANDED
        widthDp >= MediumWidthDp -> MoReadWindowSizeTier.MEDIUM
        else -> MoReadWindowSizeTier.COMPACT
    }

    fun contentHorizontalPaddingDp(tier: MoReadWindowSizeTier): Float = when (tier) {
        MoReadWindowSizeTier.COMPACT -> 20f
        MoReadWindowSizeTier.MEDIUM -> 24f
        MoReadWindowSizeTier.EXPANDED -> 32f
        MoReadWindowSizeTier.LARGE -> 40f
        MoReadWindowSizeTier.EXTRA_LARGE -> 48f
    }

    /** Responsive grid gutter aligned to Ant Design (16 + 8n) on tablet/desktop, 12dp on compact phones. */
    fun gridGutterDp(tier: MoReadWindowSizeTier): Float = when (tier) {
        MoReadWindowSizeTier.COMPACT -> 12f
        MoReadWindowSizeTier.MEDIUM -> 16f
        MoReadWindowSizeTier.EXPANDED -> 24f
        MoReadWindowSizeTier.LARGE, MoReadWindowSizeTier.EXTRA_LARGE -> 32f
    }

    fun galleryColumnCount(tier: MoReadWindowSizeTier): Int = when (tier) {
        MoReadWindowSizeTier.COMPACT -> 2
        MoReadWindowSizeTier.MEDIUM -> 3
        MoReadWindowSizeTier.EXPANDED -> 4
        MoReadWindowSizeTier.LARGE -> 5
        MoReadWindowSizeTier.EXTRA_LARGE -> 6
    }

    fun allowsCompanionPane(windowWidthDp: Float): Boolean =
        windowWidth(windowWidthDp) == MoReadWindowWidth.EXPANDED

    /** Width eligibility only; the reader additionally checks page mode and user preference. */
    fun allowsDualPage(windowWidthDp: Float, readerPaneWidthDp: Float): Boolean =
        allowsCompanionPane(windowWidthDp) && readerPaneWidthDp >= MinReaderPaneWidthDp

    fun rootBottomPaddingDp(width: MoReadWindowWidth): Float =
        if (width != MoReadWindowWidth.COMPACT) 32f else 124f
}

/** Supplied once by the app root, before rail or reader side-pane space is removed. */
internal val LocalMoReadWindowWidthDp = compositionLocalOf<Dp?> { null }

@Composable
fun rememberMoReadWindowWidth(): MoReadWindowWidth {
    val widthDp = LocalMoReadWindowWidthDp.current?.value
        ?: LocalConfiguration.current.screenWidthDp.toFloat()
    return MoReadLayoutPolicy.windowWidth(widthDp)
}

@Composable
fun rememberMoReadWindowSizeTier(): MoReadWindowSizeTier {
    val widthDp = LocalMoReadWindowWidthDp.current?.value
        ?: LocalConfiguration.current.screenWidthDp.toFloat()
    return MoReadLayoutPolicy.windowSizeTier(widthDp)
}

/** Measure before navigation takes space; descendants must not mistake pane width for window width. */
@Composable
internal fun MoReadWindowLayout(content: @Composable BoxScope.(MoReadWindowWidth) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalMoReadWindowWidthDp provides maxWidth) {
            content(MoReadLayoutPolicy.windowWidth(maxWidth.value))
        }
    }
}
