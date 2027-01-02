package com.mozhi.reader.feature.listen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.speech.SegmentVoiceTake

/**
 * Compact paper-ink multi-take switcher shown inside [SegmentTuneSheet] whenever a line has
 * at least 2 successfully synthesized takes. Lets the user step left/right, preview, and adopt
 * any earlier version at zero cloud cost.
 */
@Composable
fun SegmentTuneTakeBar(
    takes: List<SegmentVoiceTake>,
    viewingIndex: Int,
    adoptedIndex: Int,
    enabled: Boolean,
    onStep: (Int) -> Unit,
    onPreview: (SegmentVoiceTake) -> Unit,
    onAdopt: (Int, SegmentVoiceTake) -> Unit,
    modifier: Modifier = Modifier
) {
    if (takes.size < 2) return
    val safeIndex = viewingIndex.coerceIn(0, takes.lastIndex)
    val take = takes[safeIndex]
    val isAdopted = safeIndex == adoptedIndex
    val hasPrev = safeIndex > 0
    val hasNext = safeIndex < takes.lastIndex
    val directionSummary = com.mozhi.reader.ai.audiobook.PerformanceDirector
        .stripStylePrefix(take.instruction)
        .ifBlank { stringResource(R.string.sw3_take_no_direction) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.50f)),
        modifier = modifier.fillMaxWidth().testTag("segment-tune-take-bar")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { onStep(safeIndex - 1) },
                    enabled = enabled && hasPrev,
                    modifier = Modifier.size(30.dp).testTag("segment-tune-take-prev")
                ) {
                    Icon(
                        Icons.Outlined.ChevronLeft,
                        contentDescription = stringResource(R.string.sw3_take_prev),
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = stringResource(R.string.sw3_take_counter, safeIndex + 1, takes.size),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                if (isAdopted) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                    ) {
                        Text(
                            text = stringResource(R.string.sw3_take_current_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = { onStep(safeIndex + 1) },
                    enabled = enabled && hasNext,
                    modifier = Modifier.size(30.dp).testTag("segment-tune-take-next")
                ) {
                    Icon(
                        Icons.Outlined.ChevronRight,
                        contentDescription = stringResource(R.string.sw3_take_next),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "${take.speakerName} · $directionSummary",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { onPreview(take) },
                    enabled = enabled,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp).testTag("segment-tune-take-preview")
                ) {
                    Icon(Icons.Outlined.PlayArrow, null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(2.dp))
                    Text(stringResource(R.string.sw3_take_preview), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
                if (!isAdopted) {
                    TextButton(
                        onClick = { onAdopt(safeIndex, take) },
                        enabled = enabled,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp).testTag("segment-tune-take-adopt")
                    ) {
                        Icon(Icons.Outlined.Check, null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(2.dp))
                        Text(stringResource(R.string.sw3_take_adopt), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
        }
    }
}
