package com.mozhi.reader.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import java.io.File

enum class QuickPanelShotStatus { PLANNED, GENERATING, CANDIDATE, ADOPTED, FAILED }

data class QuickPanelShotItem(
    val id: String,
    val order: Int,
    val status: QuickPanelShotStatus,
    val summary: String,
    val error: String = "",
    val charOffset: Int = 0,
    val imagePath: String? = null
)

/** Live chapter storyboard shot list embedded inside [ReaderIllustrationQuickPanel]. */
@Composable
fun ReaderQuickPanelShotList(
    shots: List<QuickPanelShotItem>,
    ink: Color,
    muted: Color,
    accent: Color,
    surfaceColor: Color,
    hairline: Color,
    onJumpToShot: (QuickPanelShotItem) -> Unit = {},
    onRetryShot: (QuickPanelShotItem) -> Unit = {},
    onSwitchBuiltinAndRetry: (QuickPanelShotItem) -> Unit = {}
) {
    Column(
        modifier = Modifier.fillMaxWidth().testTag("reader-quick-shot-list"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                stringResource(R.string.v139_quick_shot_list_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = ink
            )
            if (shots.isNotEmpty()) {
                Text(
                    stringResource(R.string.v139_quick_shot_list_count, shots.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = muted
                )
            }
        }
        if (shots.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = surfaceColor,
                border = BorderStroke(1.dp, hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    stringResource(R.string.v139_quick_shot_list_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = muted,
                    modifier = Modifier.padding(14.dp)
                )
            }
        } else {
            shots.forEach { shot ->
                QuickPanelShotRow(
                    shot = shot,
                    ink = ink,
                    muted = muted,
                    accent = accent,
                    surfaceColor = surfaceColor,
                    hairline = hairline,
                    onJump = { onJumpToShot(shot) },
                    onRetry = { onRetryShot(shot) },
                    onSwitchBuiltin = { onSwitchBuiltinAndRetry(shot) }
                )
            }
        }
    }
}

@Composable
private fun QuickPanelShotRow(
    shot: QuickPanelShotItem,
    ink: Color,
    muted: Color,
    accent: Color,
    surfaceColor: Color,
    hairline: Color,
    onJump: () -> Unit,
    onRetry: () -> Unit,
    onSwitchBuiltin: () -> Unit
) {
    val errorColor = Color(0xFFB53B2C)
    val okColor = Color(0xFF2E6F4E)
    val statusColor = when (shot.status) {
        QuickPanelShotStatus.ADOPTED -> okColor
        QuickPanelShotStatus.CANDIDATE, QuickPanelShotStatus.GENERATING -> accent
        QuickPanelShotStatus.FAILED -> errorColor
        QuickPanelShotStatus.PLANNED -> muted
    }
    val statusLabel = stringResource(
        when (shot.status) {
            QuickPanelShotStatus.ADOPTED -> R.string.v139_quick_shot_status_adopted
            QuickPanelShotStatus.CANDIDATE -> R.string.v139_quick_shot_status_candidate
            QuickPanelShotStatus.GENERATING -> R.string.v139_quick_shot_status_generating
            QuickPanelShotStatus.FAILED -> R.string.v139_quick_shot_status_failed
            QuickPanelShotStatus.PLANNED -> R.string.v139_quick_shot_status_planned
        }
    )
    val thumbFile = shot.imagePath?.takeIf(String::isNotBlank)?.let(::File)?.takeIf { it.isFile && it.length() > 0L }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (shot.status == QuickPanelShotStatus.FAILED) errorColor.copy(alpha = 0.06f) else surfaceColor,
        border = BorderStroke(
            1.dp,
            if (shot.status == QuickPanelShotStatus.FAILED) errorColor.copy(alpha = 0.36f) else hairline
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(
                enabled = shot.status == QuickPanelShotStatus.ADOPTED || shot.status == QuickPanelShotStatus.CANDIDATE,
                onClick = onJump
            )
            .testTag("quick-shot-item-${shot.id}")
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(statusColor.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        thumbFile != null -> AsyncImage(
                            model = thumbFile,
                            contentDescription = shot.summary,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize()
                        )
                        shot.status == QuickPanelShotStatus.GENERATING ->
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = accent)
                        shot.status == QuickPanelShotStatus.ADOPTED || shot.status == QuickPanelShotStatus.CANDIDATE ->
                            Icon(Icons.Outlined.Image, null, tint = statusColor, modifier = Modifier.size(20.dp))
                        shot.status == QuickPanelShotStatus.FAILED ->
                            Icon(Icons.Outlined.ErrorOutline, null, tint = errorColor, modifier = Modifier.size(20.dp))
                        else ->
                            Icon(Icons.Outlined.Schedule, null, tint = muted, modifier = Modifier.size(18.dp))
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "#${shot.order + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = ink
                        )
                        Surface(
                            shape = CircleShape,
                            color = statusColor.copy(alpha = 0.14f)
                        ) {
                            Row(
                                Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (shot.status == QuickPanelShotStatus.ADOPTED) {
                                    Icon(Icons.Outlined.CheckCircle, null, tint = okColor, modifier = Modifier.size(11.dp))
                                }
                                Text(
                                    statusLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = statusColor,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                    Text(
                        shot.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (shot.status == QuickPanelShotStatus.FAILED) {
                if (shot.error.isNotBlank()) {
                    Text(
                        shot.error,
                        style = MaterialTheme.typography.labelSmall,
                        color = errorColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onRetry,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, errorColor.copy(alpha = 0.45f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("quick-shot-retry-${shot.id}")
                    ) {
                        Icon(Icons.Outlined.Refresh, null, tint = errorColor, modifier = Modifier.size(14.dp))
                        Text(
                            stringResource(R.string.v139_quick_shot_retry),
                            style = MaterialTheme.typography.labelMedium,
                            color = errorColor,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                    TextButton(
                        onClick = onSwitchBuiltin,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("quick-shot-switch-builtin-${shot.id}")
                    ) {
                        Text(
                            stringResource(R.string.v139_quick_shot_switch_builtin),
                            style = MaterialTheme.typography.labelMedium,
                            color = accent
                        )
                    }
                }
            }
        }
    }
}
