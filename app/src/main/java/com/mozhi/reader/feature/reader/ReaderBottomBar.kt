package com.mozhi.reader.feature.reader
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Theaters
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Title
import com.mozhi.reader.R
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.FormatColorText
import androidx.compose.runtime.key
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.core.datastore.CustomReaderTheme
import com.mozhi.reader.core.datastore.ReaderSettings
import com.mozhi.reader.core.datastore.ReaderTheme
import com.mozhi.reader.core.datastore.activeCustomTheme
import com.mozhi.reader.ui.components.MoReadDropdownMenu
import com.mozhi.reader.ui.components.MoReadMenuItem
import com.mozhi.reader.ui.theme.onAccent

@Composable
internal fun ReaderBottomBar(
    chapterProgress: Float,
    pageLabel: String?,
    palette: ReaderPalette,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onSeekChapter: (Float) -> Unit,
    onContents: () -> Unit,
    onBookmarks: () -> Unit,
    onSettings: () -> Unit,
    onTts: () -> Unit,
    onCompanion: () -> Unit,
    imagePick: ReaderImagePickState,
    onImagePickClick: () -> Unit,
    onImagePickModeChange: (Boolean) -> Unit,
    ids: List<String> = com.mozhi.reader.core.datastore.ReaderBottomBarItems.DEFAULT,
    onSaveIds: (List<String>) -> Unit = {}, onSearch: () -> Unit = {},
    onIllustrateChapter: (() -> Unit)? = null,
    onImageQuickPanelClick: () -> Unit = onImagePickClick
) {
    var more by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(false) }
    val callbacks = mapOf("contents" to onContents, "bookmarks" to onBookmarks, "layout" to onSettings,
        "tts" to onTts, "companion" to onCompanion, "image" to onImagePickClick, "search" to onSearch)
    val shown = com.mozhi.reader.core.datastore.ReaderBottomBarItems.normalize(ids)
    if (edit) ReaderBottomBarEditor(shown, palette, onDismiss = { edit = false }, onSave = { onSaveIds(it); edit = false })
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ChapterHelm(
            chapterProgress = chapterProgress,
            pageLabel = pageLabel,
            palette = palette,
            onPrevChapter = onPrevChapter,
            onNextChapter = onNextChapter,
            onSeekChapter = onSeekChapter
        )

        Surface(
            shape = RoundedCornerShape(22.dp),
            color = palette.glass,
            border = BorderStroke(1.dp, palette.glassBorder),
            shadowElevation = 0.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(5.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                shown.forEach { id ->
                    if (id == "image") ReaderImageDockButton(palette, imagePick.active, onImagePickClick, onImagePickModeChange,
                        Modifier.weight(1f), paragraph = imagePick.paragraph, onIllustrateChapter = onIllustrateChapter,
                        onQuickPanelClick = onImageQuickPanelClick)
                    else ReaderDockButton(readerActionIcon(id), stringResource(readerActionLabel(id)), palette,
                        callbacks.getValue(id), modifier = Modifier.weight(1f))
                }
                Box(Modifier.weight(1f)) {
                    ReaderDockButton(Icons.Outlined.MoreVert, stringResource(R.string.ex_more), palette, { more = true }, modifier = Modifier.fillMaxWidth())
                    MoReadDropdownMenu(more, { more = false }, palette.glassStrong, palette.onBackground, palette.glassBorder) {
                        com.mozhi.reader.core.datastore.ReaderBottomBarItems.ALL.filterNot { it in shown }.forEach { id ->
                            MoReadMenuItem(stringResource(readerActionLabel(id)), { more = false; callbacks.getValue(id)() }, icon = readerActionIcon(id))
                        }
                        MoReadMenuItem(stringResource(R.string.ex_edit_bottom_bar), { more = false; edit = true }, icon = Icons.Outlined.FormatSize)
                    }
                }
            }
        }
    }
}

/**
 * 章节导航条（demo `.helm`）：左右 36dp 玻璃圆球切章 + 中间本章进度细滑条胶囊。
 * 滑条语义为「本章进度」，拖动 = 章内跳页；全书百分比只保留在页脚。
 */
@Composable
internal fun ChapterHelm(
    chapterProgress: Float,
    pageLabel: String?,
    palette: ReaderPalette,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onSeekChapter: (Float) -> Unit
) {
    // 拖动时以本地值为准；松手提交后回落到外部状态。
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(chapterProgress) }
    val shown = if (dragging) dragValue else chapterProgress.coerceIn(0f, 1f)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HelmOrbButton(
            icon = Icons.Outlined.ChevronLeft,
            contentDescription = stringResource(R.string.reader_previous_chapter),
            palette = palette,
            onClick = onPrevChapter
        )
        Surface(
            modifier = Modifier
                .weight(1f),
            shape = RoundedCornerShape(15.dp),
            color = palette.glass,
            border = BorderStroke(1.dp, palette.glassBorder)
        ) {
            Row(
                modifier = Modifier
                    .height(30.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ChapterSliderTrack(
                    value = shown,
                    palette = palette,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("reader-chapter-progress")
                        .height(30.dp),
                    onDrag = { fraction ->
                        dragging = true
                        dragValue = fraction
                    },
                    onCommit = { fraction ->
                        dragging = false
                        onSeekChapter(fraction)
                    }
                )
                Text(
                    text = pageLabel?.takeUnless { dragging } ?: "${(shown * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.muted,
                    modifier = Modifier.padding(start = 10.dp)
                )
            }
        }
        HelmOrbButton(
            icon = Icons.Outlined.ChevronRight,
            contentDescription = stringResource(R.string.reader_next_chapter),
            palette = palette,
            onClick = onNextChapter
        )
    }
}

@Composable
private fun HelmOrbButton(
    icon: ImageVector,
    contentDescription: String,
    palette: ReaderPalette,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.88f else 1f,
        label = "helm-orb-scale"
    )
    Surface(
        modifier = Modifier
            .size(36.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        shape = CircleShape,
        color = palette.glassStrong,
        border = BorderStroke(1.dp, palette.glassBorder)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = palette.onBackground,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/** 3dp 轨道 + moss 填充 + 12dp 描边圆点 thumb 的自绘细滑条。 */
@Composable
private fun ChapterSliderTrack(
    value: Float,
    palette: ReaderPalette,
    modifier: Modifier = Modifier,
    onDrag: (Float) -> Unit,
    onCommit: (Float) -> Unit
) {
    var lastFraction by remember { mutableFloatStateOf(value) }
    Canvas(
        modifier = modifier
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val fraction = (offset.x / size.width).coerceIn(0f, 1f)
                    onCommit(fraction)
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        lastFraction = (offset.x / size.width).coerceIn(0f, 1f)
                        onDrag(lastFraction)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        lastFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                        onDrag(lastFraction)
                    },
                    onDragEnd = { onCommit(lastFraction) },
                    onDragCancel = { onCommit(lastFraction) }
                )
            }
    ) {
        val trackHeight = 3.dp.toPx()
        val centerY = size.height / 2
        val radius = trackHeight / 2
        drawRoundRect(
            color = palette.muted.copy(alpha = 0.22f),
            topLeft = Offset(0f, centerY - radius),
            size = Size(size.width, trackHeight),
            cornerRadius = CornerRadius(radius)
        )
        val filled = size.width * value.coerceIn(0f, 1f)
        if (filled > 0f) {
            drawRoundRect(
                color = palette.accent,
                topLeft = Offset(0f, centerY - radius),
                size = Size(filled, trackHeight),
                cornerRadius = CornerRadius(radius)
            )
        }
        val thumbRadius = 6.dp.toPx()
        val thumbX = filled.coerceIn(thumbRadius, (size.width - thumbRadius).coerceAtLeast(thumbRadius))
        drawCircle(
            color = palette.glassStrong,
            radius = thumbRadius,
            center = Offset(thumbX, centerY)
        )
        drawCircle(
            color = palette.accent,
            radius = thumbRadius,
            center = Offset(thumbX, centerY),
            style = Stroke(2.dp.toPx())
        )
    }
}

@Composable
internal fun ReaderDockButton(
    icon: ImageVector,
    label: String,
    palette: ReaderPalette,
    onClick: () -> Unit,
    selected: Boolean = false,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .background(
                color = if (selected) palette.accentContainer.copy(alpha = 0.72f) else Color.Transparent,
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) palette.accent else palette.onBackground,
            modifier = Modifier.size(19.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) palette.accent else palette.muted
        )
    }
}
