package com.mozhi.reader.feature.reader.novelvn

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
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
import com.mozhi.reader.core.novel.NovelVnActor
import com.mozhi.reader.core.novel.NovelVnBeat
import com.mozhi.reader.core.novel.visibleVnActors
import java.io.File

/** Full-bleed artwork never changes size when dialogue or tools are hidden. */
@Composable
internal fun VnSceneArtwork(
    beat: NovelVnBeat?, ensemble: Boolean, motion: Boolean, modifier: Modifier = Modifier,
    onImageClick: (String) -> Unit = {}
) {
    BoxWithConstraints(modifier.background(Color(0xFF172329))) {
        Crossfade(beat?.backgroundPath, animationSpec = tween(if (motion) 550 else 0), label = "vn-background") { path ->
            if (!path.isNullOrBlank()) AsyncImage(File(path), null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clickable { onImageClick(path) })
            else Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF30484B), Color(0xFF15232E), Color(0xFF0E161B)))))
        }
        val wideLayout = maxWidth > maxHeight * 1.2f
        val maximumActors = when {
            !ensemble -> 1
            maxWidth >= 960.dp -> 3
            else -> 2
        }
        val actors = visibleVnActors(beat?.actors.orEmpty(), maximumActors)
        val width = maxWidth
        val height = maxHeight
        val actorStageWidth = width * if (wideLayout) .38f else 1f
        (0..2).forEach { slot ->
            val actor = actors.firstOrNull { it.slot == slot }
            val index = actors.indexOfFirst { it.slot == slot }.coerceAtLeast(0)
            val centre = when (actors.size) {
                1 -> .5f
                2 -> if (index == 0) .29f else .71f
                else -> .18f + index * .32f
            }
            val actorWidth = actorStageWidth * when {
                wideLayout && actors.size == 2 -> .44f
                wideLayout && actors.size >= 3 -> .3f
                actors.size == 1 -> .96f
                actors.size == 2 -> .72f
                else -> .5f
            }
            AnimatedContent(
                targetState = actor,
                modifier = Modifier.align(Alignment.BottomStart).fillMaxHeight()
                    .fillMaxWidth(if (wideLayout) .38f else 1f),
                contentAlignment = Alignment.BottomStart,
                contentKey = { it?.let { visible -> visible.name to visible.spritePath } },
                transitionSpec = {
                    val identityChanged = initialState?.let { it.name to it.spritePath } !=
                        targetState?.let { it.name to it.spritePath }
                    val enter = if (motion && targetState != null) {
                        fadeIn(tween(260)) + slideInHorizontally(tween(260)) { it / 18 }
                    } else fadeIn(tween(0))
                    val exit = if (motion && identityChanged) {
                        fadeOut(tween(180)) + slideOutHorizontally(tween(180)) { -it / 18 }
                    } else fadeOut(tween(0))
                    enter togetherWith exit
                },
                label = "vn-actor-slot-$slot"
            ) { visible ->
                Box(Modifier.fillMaxSize()) {
                    visible?.let {
                        VnActorImage(it, motion, onImageClick, Modifier.align(Alignment.BottomStart)
                                .offset(x = actorStageWidth * centre - actorWidth / 2).width(actorWidth).height(height * .92f))
                    }
                }
            }
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(alpha = .17f), .22f to Color.Transparent,
            .65f to Color.Transparent, 1f to Color.Black.copy(alpha = .35f))))
    }
}

@Composable
private fun VnActorImage(actor: NovelVnActor, motion: Boolean, onImageClick: (String) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, actor.spritePath) {
        value = VnSpriteBitmapCache.load(context, actor.spritePath)
    }
    val brightness by animateFloatAsState(if (actor.active) 1f else .68f, tween(if (motion) 240 else 0), label = "vn-speaker")
    val breath = if (motion && actor.active) {
        val transition = rememberInfiniteTransition(label = "vn-breath")
        transition.animateFloat(1f, 1.012f, infiniteRepeatable(tween(4_000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "vn-breath-scale").value
    } else 1f
    val matrix = remember(brightness) { ColorMatrix().apply { setToScale(brightness, brightness, brightness, 1f) } }
    Crossfade(image, modifier.graphicsLayer { scaleX = breath; scaleY = breath; transformOrigin = TransformOrigin(.5f, 1f) },
        tween(if (motion) 260 else 0), label = "vn-expression") { bitmap ->
        if (bitmap != null) Image(bitmap, actor.name, contentScale = ContentScale.Fit,
            alignment = Alignment.BottomCenter, colorFilter = ColorFilter.colorMatrix(matrix),
            modifier = Modifier.fillMaxSize().clickable { onImageClick(actor.spritePath) })
    }
}
