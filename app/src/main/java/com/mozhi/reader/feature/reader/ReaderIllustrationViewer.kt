package com.mozhi.reader.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.mozhi.reader.R
import java.io.File

internal data class ReaderIllustrationViewerVersion(
    val id: String,
    val path: String
)

internal data class ReaderIllustrationViewerImage(
    val id: String,
    val versions: List<ReaderIllustrationViewerVersion>
)

internal data class ReaderIllustrationViewerState(
    val images: List<ReaderIllustrationViewerImage>,
    val initialImageId: String,
    val initialVersionId: String? = null
)

internal data class ReaderIllustrationViewerSlot(
    val imageId: String,
    val versionId: String,
    val versionIndex: Int,
    val versionCount: Int
)

internal data class ReaderIllustrationViewerPlan(
    val paths: List<String>,
    val initialIndex: Int,
    val slots: List<ReaderIllustrationViewerSlot> = emptyList()
)

internal fun resolveReaderIllustrationViewer(state: ReaderIllustrationViewerState): ReaderIllustrationViewerPlan {
    val flattened = state.images.flatMap { image ->
        val versions = image.versions.filter { it.path.isNotBlank() }
        versions.mapIndexed { versionIndex, version ->
            Triple(image.id, version, ReaderIllustrationViewerSlot(
                image.id, version.id, versionIndex, versions.size
            ))
        }
    }
    if (flattened.isEmpty()) return ReaderIllustrationViewerPlan(emptyList(), 0)

    val selectedIndex = flattened.indexOfFirst { (imageId, version, _) ->
        imageId == state.initialImageId && version.id == state.initialVersionId
    }.takeIf { it >= 0 }
        ?: flattened.indexOfFirst { (imageId, _, _) -> imageId == state.initialImageId }.takeIf { it >= 0 }
        ?: 0
    return ReaderIllustrationViewerPlan(
        flattened.map { it.second.path },
        selectedIndex,
        flattened.map { it.third }
    )
}

@Composable
internal fun ReaderIllustrationViewer(
    state: ReaderIllustrationViewerState,
    onDismiss: () -> Unit,
    onSwitchVersion: (imageId: String, versionId: String) -> Unit = { _, _ -> }
) {
    val plan = resolveReaderIllustrationViewer(state)
    if (plan.paths.isEmpty()) return
    val context = LocalContext.current
    var index by remember(plan.paths, plan.initialIndex) { mutableIntStateOf(plan.initialIndex) }
    var scale by remember(index) { mutableFloatStateOf(1f) }
    var offsetX by remember(index) { mutableFloatStateOf(0f) }
    var offsetY by remember(index) { mutableFloatStateOf(0f) }
    fun goTo(target: Int) {
        if (target !in plan.paths.indices || target == index) return
        val from = plan.slots.getOrNull(index)
        val to = plan.slots.getOrNull(target)
        index = target
        scale = 1f
        offsetX = 0f
        offsetY = 0f
        if (from != null && to != null && from.imageId == to.imageId && from.versionId != to.versionId) {
            onSwitchVersion(from.imageId, to.versionId)
        }
    }
    val path = plan.paths[index]
    val request = remember(path) {
        ImageRequest.Builder(context).data(File(path)).build()
    }
    val view = LocalView.current
    DisposableEffect(Unit) {
        val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val previousStatus = controller?.isAppearanceLightStatusBars
        val previousNav = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            if (previousStatus != null) controller?.isAppearanceLightStatusBars = previousStatus
            if (previousNav != null) controller?.isAppearanceLightNavigationBars = previousNav
        }
    }
    var showZoomHint by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(3200); showZoomHint = false }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Column(
            Modifier.fillMaxSize().background(Color(0xFF101114))
                .testTag("reader-illustration-viewer")
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionLeft, Key.VolumeDown -> { goTo(index - 1); true }
                        Key.DirectionRight, Key.VolumeUp -> { goTo(index + 1); true }
                        else -> false
                    }
                }
        ) {
            Surface(color = Color(0xFF1D2024)) {
                Row(Modifier.fillMaxWidth().statusBarsPadding(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.common_close), tint = Color.White)
                    }
                    Text(
                        stringResource(R.string.reader_illustration_viewer_position, index + 1, plan.paths.size),
                        Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.titleMedium
                    )
                    IconButton(onClick = { scale = (scale / 1.25f).coerceAtLeast(1f) }) {
                        Icon(Icons.Outlined.ZoomOut, stringResource(R.string.reader_illustration_viewer_zoom_out), tint = Color.White)
                    }
                    IconButton(onClick = { scale = (scale * 1.25f).coerceAtMost(6f) }) {
                        Icon(Icons.Outlined.ZoomIn, stringResource(R.string.reader_illustration_viewer_zoom_in), tint = Color.White)
                    }
                }
            }
            Box(
                Modifier.weight(1f).fillMaxWidth().clipToBounds()
                    .pointerInput(index) {
                        detectTapGestures(onDoubleTap = {
                            if (scale > 1f) {
                                scale = 1f
                                offsetX = 0f
                                offsetY = 0f
                            } else {
                                scale = 2.5f
                            }
                        })
                    }
                    .pointerInput(index, plan.paths) {
                        var totalDrag = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { totalDrag = 0f },
                            onDragEnd = {
                                if (totalDrag <= -80f) goTo(index + 1)
                                else if (totalDrag >= 80f) goTo(index - 1)
                            }
                        ) { _, dragAmount -> totalDrag += dragAmount }
                    }
                    .pointerInput(index) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 6f)
                            if (scale > 1f) {
                                offsetX += pan.x
                                offsetY += pan.y
                            } else {
                                offsetX = 0f
                                offsetY = 0f
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = request,
                    contentDescription = stringResource(R.string.reader_illustration_viewer_image),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offsetX
                        translationY = offsetY
                    }
                )
            }
            Surface(color = Color(0xFF1D2024)) {
                val currentSlot = plan.slots.getOrNull(index)
                if (currentSlot != null && currentSlot.versionCount >= 2) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag("reader-illustration-viewer-version-bar"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        IconButton(
                            enabled = currentSlot.versionIndex > 0,
                            onClick = { goTo(index - 1) },
                            modifier = Modifier.testTag("reader-illustration-viewer-version-prev")
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack,
                                stringResource(R.string.reader_art_version_previous), tint = Color.White)
                        }
                        Text(
                            stringResource(R.string.reader_art_version_bar, currentSlot.versionIndex + 1, currentSlot.versionCount),
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 8.dp).testTag("reader-illustration-viewer-version-label")
                        )
                        IconButton(
                            enabled = currentSlot.versionIndex < currentSlot.versionCount - 1,
                            onClick = { goTo(index + 1) },
                            modifier = Modifier.testTag("reader-illustration-viewer-version-next")
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowForward,
                                stringResource(R.string.reader_art_version_next), tint = Color.White)
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(enabled = index > 0, onClick = { goTo(index - 1) }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack,
                            stringResource(R.string.reader_illustration_viewer_previous), tint = Color.White)
                    }
                    Text(stringResource(R.string.reader_illustration_viewer_hint), color = Color.LightGray,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.then(if (showZoomHint) Modifier else Modifier.alpha(0f)))
                    IconButton(enabled = index < plan.paths.lastIndex, onClick = { goTo(index + 1) }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward,
                            stringResource(R.string.reader_illustration_viewer_next), tint = Color.White)
                    }
                }
            }
            Surface(color = Color(0xFF1D2024)) {
                com.mozhi.reader.ui.components.ImageExportActions(
                    path = File(path).absolutePath,
                    contentColor = Color.White,
                    equalWidth = true,
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}
