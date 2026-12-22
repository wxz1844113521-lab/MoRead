package com.mozhi.reader.feature.reader

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R

/** How adopted/generated illustrations appear inside the reading page. */
enum class IllustrationDisplayMode(val key: String) {
    /** Follow paragraph width, keep original ratio (default). */
    NATURAL("natural"),
    /** Nearly full content width with taller height budget. */
    IMMERSIVE("immersive"),
    /** Smaller preview that keeps reading rhythm. */
    SMALL("small"),
    /** Compact strip; tap opens the full-screen viewer. */
    COLLAPSIBLE("collapsible"),
    /** Full-page-like large illustration for key scenes. */
    FULLSCREEN("fullscreen"),
    /** Hide all inline illustrations for now. */
    TEXT_ONLY("text_only");

    /** Width multiplier applied to the content column. */
    val widthFraction: Float
        get() = when (this) {
            SMALL -> 0.56f
            else -> 1f
        }

    /** Height cap relative to the visible page height; null keeps the engine default. */
    val heightFraction: Float?
        get() = when (this) {
            IMMERSIVE -> 0.86f
            SMALL -> 0.30f
            COLLAPSIBLE -> null
            FULLSCREEN -> 0.96f
            else -> null
        }

    /** False prevents squishing tall modes into tiny leftover page space. */
    val allowShrinkToFit: Boolean
        get() = when (this) {
            IMMERSIVE, FULLSCREEN, COLLAPSIBLE -> false
            else -> true
        }

    /** True moves the illustration cleanly to a fresh page when it cannot fit cleanly. */
    val forcePageBreak: Boolean
        get() = this == FULLSCREEN

    /** True renders as a single-line paper-ink pill that opens the fullscreen viewer on tap. */
    val collapsedStrip: Boolean
        get() = this == COLLAPSIBLE

    companion object {
        fun fromKey(value: String?): IllustrationDisplayMode =
            entries.firstOrNull { it.key == value } ?: NATURAL
    }
}

/** Lightweight SharedPreferences store (separate from reader typography DataStore). */
internal class IllustrationDisplayPrefs(private val prefs: SharedPreferences) {
    fun load(): IllustrationDisplayMode = IllustrationDisplayMode.fromKey(prefs.getString(KEY, null))

    fun save(mode: IllustrationDisplayMode) {
        prefs.edit().putString(KEY, mode.key).apply()
    }

    companion object {
        private const val FILE = "reader_illustration_display"
        private const val KEY = "mode"
        fun open(context: Context): IllustrationDisplayPrefs =
            IllustrationDisplayPrefs(context.getSharedPreferences(FILE, Context.MODE_PRIVATE))
    }
}

internal fun illustrationDisplayLabel(mode: IllustrationDisplayMode): Int = when (mode) {
    IllustrationDisplayMode.NATURAL -> R.string.reader_illustration_style_natural
    IllustrationDisplayMode.IMMERSIVE -> R.string.reader_illustration_style_immersive
    IllustrationDisplayMode.SMALL -> R.string.reader_illustration_style_small
    IllustrationDisplayMode.COLLAPSIBLE -> R.string.reader_illustration_style_collapsible
    IllustrationDisplayMode.FULLSCREEN -> R.string.reader_illustration_style_fullscreen
    IllustrationDisplayMode.TEXT_ONLY -> R.string.reader_illustration_style_text_only
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun IllustrationDisplayModeChips(
    selected: IllustrationDisplayMode,
    onSelect: (IllustrationDisplayMode) -> Unit
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        IllustrationDisplayMode.entries.forEach { mode ->
            ReaderSelectableChip(
                label = stringResource(illustrationDisplayLabel(mode)),
                selected = mode == selected,
                tag = "reader-illustration-style-${mode.key}",
                onClick = { onSelect(mode) }
            )
        }
    }
}