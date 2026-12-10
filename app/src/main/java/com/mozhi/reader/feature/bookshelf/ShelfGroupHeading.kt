package com.mozhi.reader.feature.bookshelf

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ui.rememberAnimationsEnabled

/** The picker grows in the title's slot; counts, tags and the continue-reading card stay put. */
@Composable
internal fun ShelfGroupHeading(
    state: BookshelfUiState,
    expanded: Boolean,
    onOpenMenu: () -> Unit,
    onSelectGroup: (Long?, Boolean) -> Unit
) {
    val animate = rememberAnimationsEnabled()
    val title = when {
        state.filter.ungroupedOnly -> stringResource(R.string.sidebar_ungrouped)
        state.filter.groupId == null -> stringResource(R.string.shelf_group_all)
        else -> state.selectedGroupName
    }
    val textStyle = MaterialTheme.typography.headlineSmall
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(48.dp).testTag("shelf-group-slot"),
        contentAlignment = Alignment.CenterStart
    ) {
        val fullWidth = maxWidth.coerceAtMost(420.dp)
        val titleWidth = with(LocalDensity.current) {
            measurer.measure(title, textStyle, maxLines = 1, softWrap = false,
                constraints = Constraints(maxWidth = (fullWidth - 24.dp).roundToPx().coerceAtLeast(0)))
                .size.width.toDp() + 24.dp
        }.coerceAtMost(fullWidth)
        val showingPicker = expanded && state.groups.isNotEmpty() && !state.isSelectionMode
        val duration = if (animate) 450 else 0
        val width by animateDpAsState(if (showingPicker) fullWidth else titleWidth,
            tween(duration, easing = FastOutSlowInEasing), label = "shelf-group-width")
        val progress by animateFloatAsState(if (showingPicker) 1f else 0f,
            tween(duration, easing = FastOutSlowInEasing), label = "shelf-group-expansion")
        // One surface changes shape. Title and options never paint over one another.
        Surface(
            modifier = Modifier.width(width).height(48.dp).testTag("shelf-group-heading-surface"),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = progress),
            tonalElevation = 5.dp * progress,
            shadowElevation = 4.dp * progress
        ) {
            Box(contentAlignment = Alignment.CenterStart) {
                if (progress > 0.35f) {
                    TransientShelfGroupBar(
                        modifier = Modifier.wrapContentWidth(Alignment.Start, unbounded = true).width(fullWidth)
                            .graphicsLayer { alpha = ((progress - 0.35f) / 0.5f).coerceIn(0f, 1f) },
                        groups = state.groups,
                        selectedGroupId = state.filter.groupId,
                        ungroupedOnly = state.filter.ungroupedOnly,
                        onSelect = onSelectGroup,
                        onOpenMenu = onOpenMenu,
                        decorated = false
                    )
                }
                if (progress < 0.22f) {
                Row(
                    Modifier.width(titleWidth).height(48.dp).clickable(onClick = onOpenMenu)
                        .testTag("shelf-group-heading")
                        .graphicsLayer { alpha = (1f - progress / 0.22f).coerceIn(0f, 1f) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(title, style = textStyle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f))
                    Icon(Icons.Outlined.ExpandMore, stringResource(R.string.shelf_group_choose))
                }
                }
            }
        }
    }
}
