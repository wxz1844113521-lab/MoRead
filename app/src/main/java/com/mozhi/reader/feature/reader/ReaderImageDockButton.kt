package com.mozhi.reader.feature.reader

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.material.icons.outlined.Check
import com.mozhi.reader.R

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ReaderImageDockButton(palette: ReaderPalette, active: Boolean,
    onClick: () -> Unit, onModeChange: (Boolean) -> Unit, modifier: Modifier = Modifier, paragraph: Boolean = false,
    onIllustrateChapter: (() -> Unit)? = null, onQuickPanelClick: () -> Unit = onClick) {
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        Column(Modifier.fillMaxWidth().background(if (active) palette.accentContainer else Color.Transparent,
            RoundedCornerShape(16.dp)).testTag("reader-image-button").combinedClickable(onClick = onQuickPanelClick, onLongClick = { menu = true })
            .padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Outlined.Image, null, tint = if (active) palette.accent else palette.onBackground,
                modifier = Modifier.size(19.dp))
            Text(stringResource(R.string.selection_image), style = MaterialTheme.typography.labelSmall,
                color = if (active) palette.accent else palette.muted)
        }
        if (menu) Popup(popupPositionProvider = ReaderModePosition,
            onDismissRequest = { menu = false }, properties = PopupProperties(focusable = true)) {
            Surface(Modifier.padding(horizontal = 16.dp).widthIn(max = 280.dp).testTag("reader-image-mode-menu"),
                color = palette.glassStrong, contentColor = palette.onBackground, shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(8.dp)) {
                    if (onIllustrateChapter != null) {
                        Column(Modifier.fillMaxWidth().testTag("reader-image-chapter")
                            .combinedClickable(onClick = { menu = false; onIllustrateChapter() })
                            .padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Text(stringResource(R.string.reader_illustrate_chapter), color = palette.accent)
                            Text(stringResource(R.string.reader_illustrate_chapter_hint),
                                style = MaterialTheme.typography.bodySmall, color = palette.muted)
                        }
                    }
                    listOf(false, true).forEach { mode ->
                        Row(Modifier.fillMaxWidth().testTag("reader-image-mode-$mode").semantics { selected = paragraph == mode }
                            .combinedClickable(onClick = { menu = false; onModeChange(mode) })
                            .padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(if (mode) R.string.reader_image_mode_paragraph else R.string.reader_image_mode_word))
                                Text(stringResource(if (mode) R.string.ex_paragraph_hint else R.string.ex_word_hint),
                                    style = MaterialTheme.typography.bodySmall, color = palette.muted)
                            }
                            if (paragraph == mode) Icon(Icons.Outlined.Check, null, tint = palette.accent)
                        }
                    }
                }
            }
        }
    }
}
internal object ReaderModePosition : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
        layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val margin = 16
        val x = ((windowSize.width - popupContentSize.width) / 2).coerceIn(margin,
            (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin))
        val y = (anchorBounds.top - popupContentSize.height - 8).coerceIn(margin,
            (windowSize.height - popupContentSize.height - margin).coerceAtLeast(margin))
        return IntOffset(x, y)
    }
}
