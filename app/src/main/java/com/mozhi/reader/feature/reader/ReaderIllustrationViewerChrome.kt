package com.mozhi.reader.feature.reader

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ui.components.ImageExportController

@Composable
internal fun ViewerTopChrome(
    visible: Boolean,
    index: Int,
    totalCount: Int,
    compareCount: Int,
    zoomedIn: Boolean,
    onDismiss: () -> Unit,
    onOpenCompare: () -> Unit,
    onToggleZoom: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut(), modifier = modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.58f), Color.Transparent)))
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.42f),
                modifier = Modifier.align(Alignment.CenterStart).size(40.dp).testTag("reader-viewer-back")
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.common_close), tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color.Black.copy(alpha = 0.42f),
                modifier = Modifier.align(Alignment.Center).testTag("reader-viewer-counter")
            ) {
                Text(
                    text = "${index + 1} / $totalCount",
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
            if (compareCount >= 2) {
                ViewerCompareEntryButton(
                    count = compareCount,
                    onClick = onOpenCompare,
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            } else {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.42f),
                    modifier = Modifier.align(Alignment.CenterEnd).size(40.dp).testTag("reader-viewer-zoom")
                ) {
                    IconButton(onClick = onToggleZoom) {
                        Icon(
                            if (zoomedIn) Icons.Outlined.ZoomOut else Icons.Outlined.ZoomIn,
                            stringResource(R.string.v1394_viewer_zoom_reset),
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ViewerBottomChrome(
    visible: Boolean,
    currentSlot: ReaderIllustrationViewerSlot?,
    export: ImageExportController,
    onStep: (Int) -> Unit,
    isCurrentAdopted: Boolean = true,
    onAdoptCurrent: (() -> Unit)? = null,
    onOpenActions: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut(), modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f))))
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (currentSlot != null && currentSlot.versionCount >= 2 && !isCurrentAdopted && onAdoptCurrent != null) {
                Surface(
                    onClick = onAdoptCurrent,
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0xFFEDE7DC),
                    contentColor = Color(0xFF1A1917),
                    modifier = Modifier.testTag("reader-viewer-adopt-version")
                ) {
                    Text(
                        stringResource(R.string.v145_viewer_set_as_inline),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                    )
                }
            } else if (currentSlot != null && currentSlot.versionCount >= 2 && isCurrentAdopted) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color.White.copy(alpha = 0.16f),
                    contentColor = Color(0xFFEDE7DC),
                    modifier = Modifier.testTag("reader-viewer-current-inline-badge")
                ) {
                    Text(
                        stringResource(R.string.v146_viewer_current_inline),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }
            if (currentSlot != null && currentSlot.versionCount >= 2) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color.Black.copy(alpha = 0.48f),
                    modifier = Modifier.testTag("reader-illustration-viewer-version-bar")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ViewerMiniStep("‹", currentSlot.versionIndex > 0, "reader-illustration-viewer-version-prev") {
                            onStep(-1)
                        }
                        Text(
                            stringResource(R.string.reader_art_version_bar, currentSlot.versionIndex + 1, currentSlot.versionCount),
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 8.dp).testTag("reader-illustration-viewer-version-label")
                        )
                        ViewerMiniStep("›", currentSlot.versionIndex < currentSlot.versionCount - 1, "reader-illustration-viewer-version-next") {
                            onStep(1)
                        }
                    }
                }
            }
            val exportToast = export.message?.takeIf(String::isNotBlank)
            if (export.working || exportToast != null) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0xFF1C1C1E).copy(alpha = 0.85f),
                    contentColor = Color.White,
                    modifier = Modifier.testTag("reader-viewer-export-status")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (export.working) {
                            CircularProgressIndicator(strokeWidth = 2.dp, color = Color.White, modifier = Modifier.size(14.dp))
                        }
                        if (exportToast != null) {
                            Text(exportToast, style = MaterialTheme.typography.labelMedium, color = Color.White)
                        }
                    }
                }
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color(0xFF1C1C1E).copy(alpha = 0.72f),
                modifier = Modifier.testTag("reader-viewer-action-pill")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (Build.VERSION.SDK_INT >= 29) {
                        ViewerPillAction(Icons.Outlined.PhotoLibrary, stringResource(R.string.v1394_viewer_save), export.enabled, export.saveGallery)
                    } else {
                        ViewerPillAction(Icons.Outlined.SaveAlt, stringResource(R.string.v1394_viewer_save), export.enabled, export.saveDocument)
                    }
                    ViewerPillAction(Icons.Outlined.FolderOpen, stringResource(R.string.v1394_viewer_export), export.enabled, export.saveDocument)
                    ViewerPillAction(Icons.Outlined.Share, stringResource(R.string.v1394_viewer_share), export.enabled, export.shareImage)
                    if (onOpenActions != null) {
                        ViewerPillAction(
                            Icons.Outlined.Tune,
                            stringResource(R.string.v146_viewer_more_edit),
                            true,
                            onOpenActions
                        )
                    }
                }
            }
        }
    }
}
