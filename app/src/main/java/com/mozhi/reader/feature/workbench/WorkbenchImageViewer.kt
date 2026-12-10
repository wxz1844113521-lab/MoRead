package com.mozhi.reader.feature.workbench

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Brightness6
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.request.ImageRequest
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.min

@Composable
internal fun Checkerboard(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val cell = 12.dp.toPx()
        for (x in 0..(size.width / cell).toInt()) for (y in 0..(size.height / cell).toInt()) {
            drawRect(if ((x + y) % 2 == 0) Color(0xFFCBCBCB) else Color(0xFFEDEDED), Offset(x * cell, y * cell), Size(cell, cell))
        }
    }
}

/** High-resolution decoding is bounded to 12MP; pan limits follow the fitted image bounds. */
@Composable
internal fun WorkbenchImageViewer(paths: List<String>, initial: Int = 0, onDismiss: () -> Unit) {
    if (paths.isEmpty()) return
    val context = LocalContext.current
    val density = LocalDensity.current
    var index by remember(paths, initial) { mutableIntStateOf(initial.coerceIn(paths.indices)) }
    var scale by remember(index) { mutableFloatStateOf(1f) }
    var pan by remember(index) { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(Size.Zero) }
    var backgroundMode by remember(paths) { mutableIntStateOf(0) }
    val viewportW = with(density) { context.resources.displayMetrics.widthPixels.toFloat() * .97f }
    val viewportH = with(density) { (context.resources.displayMetrics.heightPixels - 180 * density.density).coerceAtLeast(500 * density.density) }
    val decodeSize by produceState(1920 to 1920, paths[index], viewportW, viewportH) {
        value = withContext(Dispatchers.IO) {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(paths[index], options)
            val maxW = options.outWidth.takeIf { it > 0 } ?: 1920
            val maxH = options.outHeight.takeIf { it > 0 } ?: 1920
            val targetLong = min(maxOf(maxW, maxH), (maxOf(viewportW, viewportH) * 3.5f).toInt().coerceAtLeast(1920).coerceAtMost(4096))
            val ratio = targetLong.toFloat() / maxOf(maxW, maxH)
            var w = (maxW * ratio).toInt().coerceAtLeast(1); var h = (maxH * ratio).toInt().coerceAtLeast(1)
            val area = w.toLong() * h
            if (area > 12_000_000) { val fit = kotlin.math.sqrt(12_000_000.0 / area).toFloat(); w = (w * fit).toInt().coerceAtLeast(1); h = (h * fit).toInt().coerceAtLeast(1) }
            w to h
        }
    }
    val request = remember(paths[index], decodeSize) { ImageRequest.Builder(context).data(File(paths[index])).size(decodeSize.first, decodeSize.second).build() }
    val sourceSize by produceState(0 to 0, paths[index]) { value = withContext(Dispatchers.IO) {
        BitmapFactory.Options().let { opts -> opts.inJustDecodeBounds = true; BitmapFactory.decodeFile(paths[index], opts); opts.outWidth.coerceAtLeast(0) to opts.outHeight.coerceAtLeast(0) }
    } }
    val imageWidth = sourceSize.first.toFloat(); val imageHeight = sourceSize.second.toFloat()
    val foreground = Color.White
    val buttonColors = ButtonDefaults.textButtonColors(contentColor = foreground)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Color(0xFF101114)).systemBarsPadding()) {
            Surface(color = Color(0xFF1D2024), tonalElevation = 4.dp) {
                Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.common_close), tint = foreground) }
                    Column(Modifier.weight(1f)) {
                        Text("${index + 1}/${paths.size}", color = foreground, style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.wb_viewer_help), color = Color.LightGray, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                    IconButton(onClick = { backgroundMode = (backgroundMode + 1) % 3 }) {
                        Icon(Icons.Outlined.Brightness6, stringResource(when (backgroundMode) { 0 -> R.string.wb_viewer_dark; 1 -> R.string.wb_viewer_light; else -> R.string.wb_viewer_checker }), tint = foreground)
                    }
                    IconButton(onClick = { scale = 1f; pan = Offset.Zero }) { Icon(Icons.Outlined.ZoomOutMap, stringResource(R.string.wb_zoom_reset), tint = foreground) }
                }
            }
            val zoomDescription = stringResource(R.string.wb_zoom_level, (scale * 100).toInt())
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds().onSizeChanged { viewport = Size(it.width.toFloat(), it.height.toFloat()) }.testTag("workbench-image-viewport")
                .semantics { stateDescription = zoomDescription }
                .pointerInput(index, imageWidth, imageHeight) {
                    detectTapGestures(onDoubleTap = { tap ->
                        if (scale > 1f) { scale = 1f; pan = Offset.Zero }
                        else { scale = 2.5f; pan = (tap - Offset(size.width / 2f, size.height / 2f)) * -1.5f; pan = clampViewerPan(pan, size.width.toFloat(), size.height.toFloat(), imageWidth, imageHeight, scale) }
                    })
                }
                .pointerInput(index, imageWidth, imageHeight) { detectTransformGestures { centroid, delta, zoom, _ ->
                    val next = (scale * zoom).coerceIn(1f, 6f)
                    val ratio = next / scale
                    val local = centroid - Offset(size.width / 2f, size.height / 2f)
                    val moved = local - (local - pan) * ratio + delta
                    scale = next
                    pan = if (next == 1f) Offset.Zero else clampViewerPan(moved, size.width.toFloat(), size.height.toFloat(), imageWidth, imageHeight, next)
                } }, contentAlignment = Alignment.Center) {
                Box(Modifier.matchParentSize().background(when (backgroundMode) { 0 -> Color(0xFF15171A); 1 -> Color(0xFFF2F0E9); else -> Color.Transparent }))
                if (backgroundMode == 2) Checkerboard(Modifier.matchParentSize())
                var failed by remember(paths[index]) { mutableStateOf(false) }
                var loaded by remember(paths[index]) { mutableStateOf(false) }
                AsyncImage(request, stringResource(R.string.wb_art), contentScale = ContentScale.Fit,
                    onLoading = { loaded = false; failed = false }, onSuccess = { loaded = true; failed = false }, onError = { failed = true },
                    modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = pan.x; translationY = pan.y })
                if (!loaded && !failed) CircularProgressIndicator(Modifier.align(Alignment.Center), color = foreground)
                if (failed) Text(stringResource(R.string.wb_viewer_error), Modifier.align(Alignment.Center).padding(24.dp), color = foreground)
            }
            Surface(color = Color(0xFF1D2024)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 70.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { index--; scale = 1f; pan = Offset.Zero }, enabled = index > 0, colors = buttonColors, contentPadding = PaddingValues(4.dp)) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, null); Text(stringResource(R.string.wb_previous_candidate)) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { scale = (scale / 1.25f).coerceAtLeast(1f); pan = clampViewerPan(pan, viewport.width, viewport.height, imageWidth, imageHeight, scale) }) { Icon(Icons.Outlined.ZoomOut, stringResource(R.string.wb_zoom_out), tint = foreground) }
                        Text("${(scale * 100).toInt()}%", color = foreground)
                        IconButton(onClick = { scale = (scale * 1.25f).coerceAtMost(6f) }) { Icon(Icons.Outlined.ZoomIn, stringResource(R.string.wb_zoom_in), tint = foreground) }
                    }
                    TextButton(onClick = { index++; scale = 1f; pan = Offset.Zero }, enabled = index < paths.lastIndex, colors = buttonColors, contentPadding = PaddingValues(4.dp)) { Text(stringResource(R.string.wb_next_candidate)); Icon(Icons.AutoMirrored.Outlined.ArrowForward, null) }
                }
            }
        }
    }
}

internal fun clampViewerPan(pan: Offset, viewportW: Float, viewportH: Float, imageW: Float, imageH: Float, scale: Float): Offset {
    if (imageW <= 0 || imageH <= 0 || scale <= 1f) return Offset.Zero
    val fit = min(viewportW / imageW, viewportH / imageH)
    val maxX = ((imageW * fit * scale - viewportW) / 2f).coerceAtLeast(0f)
    val maxY = ((imageH * fit * scale - viewportH) / 2f).coerceAtLeast(0f)
    return Offset(pan.x.coerceIn(-maxX, maxX), pan.y.coerceIn(-maxY, maxY))
}
