package com.mozhi.reader.feature.illustration

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.ui.components.ImageExportActions
import com.mozhi.reader.ui.components.MoReadPageDialog
import java.io.File

/**
 * 作品全屏灯箱。
 *
 * 上游绘图台的看图体验是「点开就是全屏、双指放大、同一处反复重绘的历史可以就地对比」，
 * 这里保持同样的行为：不新增数据表，同位置历史直接由章节 + 字符锚点在内存里分组。
 * 灯箱只读现有作品，收藏、导出和删除仍复用工作台已有的动作。
 */
@Composable
internal fun StudioLightbox(
    item: IllustrationEntity,
    gallery: List<IllustrationEntity>,
    onDismiss: () -> Unit,
    onSelect: (IllustrationEntity) -> Unit,
    onFavorite: (IllustrationEntity) -> Unit,
    onDetail: (IllustrationEntity) -> Unit
) {
    val history = remember(item.id, gallery) { StudioWorkbench.historyAt(gallery, item) }
    val position = StudioWorkbench.historyIndex(history, item)
    val file = remember(item.imagePath) { File(item.imagePath) }
    val exists = remember(item.imagePath) { file.isFile }
    var scale by remember(item.id) { mutableFloatStateOf(1f) }
    var pan by remember(item.id) { mutableStateOf(Offset.Zero) }
    val listState = rememberLazyListState()

    LaunchedEffect(item.id, history.size) {
        if (history.size > 1) listState.animateScrollToItem(position.coerceIn(0, history.lastIndex))
    }

    MoReadPageDialog(onDismiss) {
        Box(Modifier.fillMaxSize().background(Color.Black).testTag("workbench-lightbox")) {
            Box(
                Modifier.fillMaxSize().pointerInput(item.id) {
                    detectTransformGestures { _, panChange, zoomChange, _ ->
                        val next = (scale * zoomChange).coerceIn(1f, 4f)
                        scale = next
                        pan = if (next <= 1f) Offset.Zero else pan + panChange
                    }
                },
                contentAlignment = Alignment.Center
            ) {
                if (exists) {
                    AsyncImage(
                        model = file,
                        contentDescription = stringResource(R.string.image_studio_lightbox),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 72.dp)
                            .graphicsLayer(scaleX = scale, scaleY = scale, translationX = pan.x, translationY = pan.y)
                            .testTag("lightbox-image")
                    )
                } else {
                    Text(
                        stringResource(R.string.image_studio_lightbox_missing),
                        Modifier.padding(32.dp),
                        color = Color.White.copy(alpha = .8f),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            LightboxTopBar(
                item = item,
                history = history,
                position = position,
                onDismiss = onDismiss,
                onFavorite = { onFavorite(item) },
                modifier = Modifier.align(Alignment.TopCenter)
            )
            LightboxBottomBar(
                item = item,
                history = history,
                position = position,
                listState = listState,
                exists = exists,
                scale = scale,
                onSelect = { next -> scale = 1f; pan = Offset.Zero; onSelect(next) },
                onResetZoom = { scale = 1f; pan = Offset.Zero },
                onDetail = { onDetail(item) },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }
}

@Composable
private fun LightboxTopBar(
    item: IllustrationEntity,
    history: List<IllustrationEntity>,
    position: Int,
    onDismiss: () -> Unit,
    onFavorite: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier.fillMaxWidth().background(Color.Black.copy(alpha = .42f))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onDismiss, modifier = Modifier.testTag("lightbox-close")) {
            Icon(Icons.Outlined.Close, stringResource(R.string.image_studio_lightbox_close), tint = Color.White)
        }
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(
                stringResource(R.string.image_studio_lightbox),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )
            val chapter = item.chapterIndex
            val caption = when {
                history.size > 1 -> stringResource(
                    R.string.image_studio_lightbox_history_position, position + 1, history.size
                )
                chapter != null -> stringResource(R.string.image_studio_chapter, chapter + 1)
                else -> stringResource(R.string.image_studio_lightbox_no_anchor)
            }
            Text(
                caption,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = .72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onFavorite, modifier = Modifier.testTag("lightbox-favorite")) {
            Icon(
                if (item.favorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                stringResource(
                    if (item.favorite) R.string.image_studio_workbench_unfavorite
                    else R.string.image_studio_workbench_favorite
                ),
                tint = if (item.favorite) MaterialTheme.colorScheme.primary else Color.White
            )
        }
    }
}

@Composable
private fun LightboxBottomBar(
    item: IllustrationEntity,
    history: List<IllustrationEntity>,
    position: Int,
    listState: androidx.compose.foundation.lazy.LazyListState,
    exists: Boolean,
    scale: Float,
    onSelect: (IllustrationEntity) -> Unit,
    onResetZoom: () -> Unit,
    onDetail: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(modifier.fillMaxWidth(), color = Color.Black.copy(alpha = .58f)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            if (history.size > 1) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(R.string.image_studio_lightbox_history),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = .82f)
                    )
                    IconButton(
                        onClick = { StudioWorkbench.historyStep(history, item, -1)?.let(onSelect) },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                            stringResource(R.string.image_studio_lightbox_previous),
                            tint = Color.White
                        )
                    }
                    IconButton(
                        onClick = { StudioWorkbench.historyStep(history, item, 1)?.let(onSelect) },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                            stringResource(R.string.image_studio_lightbox_next),
                            tint = Color.White
                        )
                    }
                }
                LazyRow(
                    state = listState,
                    modifier = Modifier.fillMaxWidth().testTag("lightbox-history"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(history, key = { it.id }) { entry ->
                        val selected = entry.id == item.id
                        Box(
                            Modifier.size(56.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else Color.White.copy(alpha = .24f),
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .testTag("lightbox-history-${entry.id}")
                        ) {
                            AsyncImage(
                                File(entry.imagePath),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (scale > 1.01f) {
                    TextButton(onClick = onResetZoom, modifier = Modifier.testTag("lightbox-reset-zoom")) {
                        Text(
                            stringResource(R.string.image_studio_lightbox_reset_zoom),
                            color = Color.White
                        )
                    }
                }
                TextButton(onClick = onDetail, modifier = Modifier.testTag("lightbox-detail")) {
                    Icon(Icons.Outlined.Info, null, Modifier.size(18.dp), tint = Color.White)
                    Text(
                        stringResource(R.string.image_studio_lightbox_detail),
                        Modifier.padding(start = 6.dp),
                        color = Color.White
                    )
                }
                Box(Modifier.weight(1f))
                ImageExportActions(
                    path = item.imagePath.takeIf { exists },
                    menuTrigger = { enabled, _, open ->
                        TextButton(onClick = open, enabled = enabled, modifier = Modifier.testTag("lightbox-export")) {
                            Icon(Icons.Outlined.Download, null, Modifier.size(18.dp), tint = Color.White)
                            Text(
                                stringResource(R.string.image_studio_lightbox_export),
                                Modifier.padding(start = 6.dp),
                                color = Color.White
                            )
                        }
                    }
                )
            }
        }
    }
}
