package com.mozhi.reader.feature.reader.novelvn

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.core.media.SpriteCutoutCache
import com.mozhi.reader.core.media.SpriteFraming
import com.mozhi.reader.core.novel.NovelVnActor
import com.mozhi.reader.core.novel.NovelVnBeat
import com.mozhi.reader.core.novel.visibleVnActors
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Full-bleed artwork never changes size when dialogue or tools are hidden. */
@Composable
internal fun VnSceneArtwork(beat: NovelVnBeat?, ensemble: Boolean, motion: Boolean, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.background(Color(0xFF172329))) {
        Crossfade(beat?.backgroundPath, animationSpec = tween(if (motion) 550 else 0), label = "vn-background") { path ->
            if (!path.isNullOrBlank()) AsyncImage(File(path), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF30484B), Color(0xFF15232E), Color(0xFF0E161B)))))
        }
        val actors = visibleVnActors(beat?.actors.orEmpty(), if (!ensemble) 1 else if (maxWidth >= 600.dp) 3 else 2)
        val width = maxWidth
        val height = maxHeight
        actors.forEachIndexed { index, actor -> key(actor.name) {
            val centre = when (actors.size) { 1 -> .5f; 2 -> if (index == 0) .29f else .71f; else -> .18f + index * .32f }
            val actorWidth = width * when (actors.size) { 1 -> .96f; 2 -> .72f; else -> .5f }
            VnActorImage(actor, motion, Modifier.align(Alignment.BottomStart)
                .offset(x = width * centre - actorWidth / 2).width(actorWidth).height(height * .92f))
        } }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(alpha = .17f), .22f to Color.Transparent,
            .65f to Color.Transparent, 1f to Color.Black.copy(alpha = .35f))))
    }
}

@Composable
private fun VnActorImage(actor: NovelVnActor, motion: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, actor.spritePath) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val path = SpriteCutoutCache.resolvePath(context, actor.spritePath)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                val options = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                    inSampleSize = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / inSampleSize > 1600) inSampleSize *= 2
                }
                val source = BitmapFactory.decodeFile(path, options) ?: return@runCatching null
                val pixels = IntArray(source.width * source.height)
                source.getPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
                val frame = SpriteFraming.stageFrame(pixels, source.width, source.height)
                val framed = Bitmap.createBitmap(source, frame.x, frame.y, frame.width, frame.height)
                if (framed !== source) source.recycle()
                framed.asImageBitmap()
            }.getOrNull()
        }
    }
    val brightness by animateFloatAsState(if (actor.active) 1f else .68f, tween(if (motion) 240 else 0), label = "vn-speaker")
    val breath = if (motion) {
        val transition = rememberInfiniteTransition(label = "vn-breath")
        transition.animateFloat(1f, 1.012f, infiniteRepeatable(tween(4_000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "vn-breath-scale").value
    } else 1f
    val matrix = remember(brightness) { ColorMatrix().apply { setToScale(brightness, brightness, brightness, 1f) } }
    Crossfade(image, modifier.graphicsLayer { scaleX = breath; scaleY = breath; transformOrigin = TransformOrigin(.5f, 1f) },
        tween(if (motion) 260 else 0), label = "vn-expression") { bitmap ->
        if (bitmap != null) Image(bitmap, actor.name, contentScale = ContentScale.Fit,
            alignment = Alignment.BottomCenter, colorFilter = ColorFilter.colorMatrix(matrix), modifier = Modifier.fillMaxSize())
    }
}
