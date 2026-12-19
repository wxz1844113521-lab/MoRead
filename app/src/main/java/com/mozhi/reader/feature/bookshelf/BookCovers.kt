package com.mozhi.reader.feature.bookshelf

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import com.mozhi.reader.ui.theme.moReadMetrics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.BookReadState
import com.mozhi.reader.core.database.entity.label
import com.mozhi.reader.core.database.entity.isPinned
import com.mozhi.reader.core.database.entity.readState
import com.mozhi.reader.core.library.BookReadSpan
import com.mozhi.reader.core.library.cleanedAuthorName
import com.mozhi.reader.core.library.coverDisplayTitle
import com.mozhi.reader.core.library.readFraction
import com.mozhi.reader.core.library.readPercent
import com.mozhi.reader.ui.MoReadWindowWidth
import com.mozhi.reader.ui.rememberMoReadWindowWidth
import com.mozhi.reader.ui.theme.MoReadTokens
import java.io.File

@Composable
internal fun BookCover(
    book: BookEntity,
    readSpan: BookReadSpan?,
    modifier: Modifier
) {
    val tablet = rememberMoReadWindowWidth() != MoReadWindowWidth.COMPACT
    val coverFile = com.mozhi.reader.ui.components.rememberLocalImageFile(book.coverPath)
    val progress = readFraction(book, readSpan)
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(durationMillis = 420),
        label = "book-progress"
    )
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(if (tablet) 4.dp else moReadMetrics().radiusFor(12)),
        color = coverColor(book.title),
        shadowElevation = 10.dp
    ) {
        Box(Modifier.fillMaxSize()) {
            if (coverFile != null) {
                AsyncImage(
                    model = coverFile,
                    contentDescription = book.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                FallbackCover(book = book, modifier = Modifier.fillMaxSize())
            }

            // 左下角玻璃小胶囊进度徽章。
            Surface(
                shape = MoReadTokens.CapsuleShape,
                color = Color.Black.copy(alpha = 0.34f),
                contentColor = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
            ) {
                Text(
                    text = when (val state = book.readState()) {
                        BookReadState.READING -> "${readPercent(animatedProgress)}%"
                        else -> state.label()
                    },
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            if (book.isPinned) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.38f),
                    contentColor = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .size(22.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.PushPin,
                            contentDescription = "已置顶",
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun CompactBookArtwork(book: BookEntity, modifier: Modifier) {
    val coverFile = com.mozhi.reader.ui.components.rememberLocalImageFile(book.coverPath)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(moReadMetrics().radiusFor(12)),
        color = coverColor(book.title),
        shadowElevation = 7.dp
    ) {
        Box(Modifier.fillMaxSize()) {
            if (coverFile != null) {
                AsyncImage(
                    model = coverFile,
                    contentDescription = book.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                FallbackCover(
                    book = book,
                    modifier = Modifier.fillMaxSize(),
                    compact = true
                )
            }
        }
    }
}

/** 封面缺图 fallback：左侧书脊线 + 横排主标题与作者，底部留给进度徽章，避免裁切与半字。 */
@Composable
private fun FallbackCover(
    book: BookEntity,
    modifier: Modifier,
    compact: Boolean = false
) {
    val base = coverColor(book.title)
    val title = remember(book.title) { coverDisplayTitle(book.title) }
    val author = remember(book.author) { cleanedAuthorName(book.author).orEmpty() }
    BoxWithConstraints(
        modifier = modifier.background(
            Brush.linearGradient(
                listOf(
                    base.copy(alpha = 0.94f),
                    base,
                    Color.Black.copy(alpha = 0.52f)
                )
            )
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(if (compact) 3.dp else 5.dp)
                .padding(start = if (compact) 1.dp else 2.dp)
                .background(Color.White.copy(alpha = 0.30f))
        )
        val narrow = compact || maxWidth < 100.dp || maxHeight < 140.dp
        val titleLines = when {
            maxHeight < 84.dp -> 2
            narrow -> 3
            else -> 4
        }
        val titleStyle = if (narrow) MaterialTheme.typography.labelMedium else MaterialTheme.typography.titleMedium
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = if (narrow) 9.dp else 13.dp,
                    top = if (narrow) 8.dp else 14.dp,
                    end = if (narrow) 6.dp else 10.dp,
                    bottom = if (narrow) 8.dp else 12.dp
                ),
            verticalArrangement = Arrangement.Top
        ) {
            Text(
                text = title,
                style = titleStyle,
                fontWeight = FontWeight.Bold,
                color = Color.White.copy(alpha = 0.96f),
                maxLines = titleLines,
                overflow = TextOverflow.Ellipsis,
                lineHeight = if (narrow) 15.sp else 20.sp
            )
            if (author.isNotBlank()) {
                Spacer(Modifier.height(if (narrow) 4.dp else 8.dp))
                Text(
                    text = author,
                    style = if (narrow) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.74f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** 无封面时的占位底色：中性深灰阶，按书名 hash 取一档，黑白主题下不跳色。 */
internal fun coverColor(title: String): Color {
    val palette = listOf(
        Color(0xFF2B2B2B),
        Color(0xFF3A3A3A),
        Color(0xFF484848),
        Color(0xFF565656),
        Color(0xFF333333),
        Color(0xFF414141),
        Color(0xFF4F4F4F)
    )
    return palette[(title.hashCode() and Int.MAX_VALUE) % palette.size]
}
