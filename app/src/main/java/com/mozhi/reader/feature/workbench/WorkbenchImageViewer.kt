package com.mozhi.reader.feature.workbench

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import java.io.File

@Composable
internal fun Checkerboard(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val cell = 12.dp.toPx()
        for (x in 0..(size.width / cell).toInt()) for (y in 0..(size.height / cell).toInt()) {
            drawRect(if ((x + y) % 2 == 0) Color(0xFFCBCBCB) else Color(0xFFEDEDED), Offset(x * cell, y * cell), Size(cell, cell))
        }
    }
}

/** Coil's constraints bound decoding to the viewport. Transforming never forces full-size decoding. */
@Composable
internal fun WorkbenchImageViewer(paths: List<String>, initial: Int = 0, onDismiss: () -> Unit) {
    if (paths.isEmpty()) return
    var index by remember(paths, initial) { mutableIntStateOf(initial.coerceIn(paths.indices)) }
    var scale by remember(index) { mutableFloatStateOf(1f) }
    var pan by remember(index) { mutableStateOf(Offset.Zero) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color(0xFF141414)).systemBarsPadding()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
                Spacer(Modifier.weight(1f))
                Text("${index + 1}/${paths.size}", color = Color.White)
                TextButton(onClick = { scale = 1f; pan = Offset.Zero }) { Text(stringResource(R.string.wb_zoom_reset)) }
            }
            val zoomDescription = stringResource(R.string.wb_zoom_level, (scale * 100).toInt())
            Box(Modifier.weight(1f).fillMaxWidth().testTag("workbench-image-viewport")
                .semantics { stateDescription = zoomDescription }
                .pointerInput(index) { detectTapGestures(onDoubleTap = { scale = 1f; pan = Offset.Zero }) }
                .pointerInput(index) { detectTransformGestures { _, delta, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 6f)
                    pan = if (scale == 1f) Offset.Zero else (pan + delta).let {
                        Offset(it.x.coerceIn(-size.width * (scale - 1) / 2, size.width * (scale - 1) / 2),
                            it.y.coerceIn(-size.height * (scale - 1) / 2, size.height * (scale - 1) / 2))
                    }
                } }, contentAlignment = Alignment.Center) {
                Checkerboard(Modifier.matchParentSize())
                AsyncImage(File(paths[index]), stringResource(R.string.wb_art), contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = pan.x; translationY = pan.y })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { index-- }, enabled = index > 0) { Text(stringResource(R.string.wb_previous_candidate)) }
                TextButton(onClick = { index++ }, enabled = index < paths.lastIndex) { Text(stringResource(R.string.wb_next_candidate)) }
            }
        }
    }
}
