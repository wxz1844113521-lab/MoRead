package com.mozhi.reader.feature.bookshelf

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.offset
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.ShelfGroupEntity

@Composable
internal fun TransientShelfGroupBar(
    modifier: Modifier = Modifier,
    groups: List<ShelfGroupEntity>,
    selectedGroupId: Long?,
    ungroupedOnly: Boolean,
    onSelect: (Long?, Boolean) -> Unit,
    onOpenMenu: (() -> Unit)? = null,
    motion: ShelfGroupMotionState? = null,
    decorated: Boolean = true
) {
    val selections = shelfGroupSelections(groups)
    val scroll = rememberScrollState()
    var viewportWidth by remember { mutableStateOf(0) }
    var selectedBounds by remember(selectedGroupId, ungroupedOnly) { mutableStateOf<Pair<Int, Int>?>(null) }
    LaunchedEffect(selectedBounds, viewportWidth, scroll.maxValue) {
        val (start, end) = selectedBounds ?: return@LaunchedEffect
        if (viewportWidth <= 0) return@LaunchedEffect
        val target = when {
            start < scroll.value -> start
            end > scroll.value + viewportWidth -> end - viewportWidth
            else -> scroll.value
        }.coerceIn(0, scroll.maxValue)
        if (motion?.isSwipeActive() != true) scroll.animateScrollTo(target)
    }
    Surface(
        modifier = modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .height(48.dp)
            .testTag("transient-shelf-group-bar"),
        shape = RoundedCornerShape(24.dp),
        color = if (decorated) MaterialTheme.colorScheme.surface else Color.Transparent,
        tonalElevation = if (decorated) 5.dp else 0.dp,
        shadowElevation = if (decorated) 4.dp else 0.dp
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).onSizeChanged { viewportWidth = it.width }) {
        Row(Modifier.fillMaxWidth().horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            selections.forEach { selection ->
                val selected = selection.groupId == selectedGroupId && selection.ungroupedOnly == ungroupedOnly
                val label = when {
                    selection.ungroupedOnly -> stringResource(R.string.sidebar_ungrouped)
                    selection.groupId == null -> stringResource(R.string.shelf_group_all)
                    else -> groups.firstOrNull { it.id == selection.groupId }?.let { group ->
                        if (group.parentId == null) group.name else "└ ${group.name}"
                    }.orEmpty()
                }
                Box(
                    Modifier.height(48.dp).widthIn(min = 48.dp, max = 180.dp)
                        .selectable(selected, role = Role.Tab,
                            onClick = { if (!selected) onSelect(selection.groupId, selection.ungroupedOnly) })
                        .onGloballyPositioned {
                            if (selected) {
                                val start = it.positionInParent().x.toInt()
                                selectedBounds = start to start + it.size.width
                            }
                        }
                        .testTag("transient-shelf-group-${selection.groupId ?: if (selection.ungroupedOnly) "ungrouped" else "all"}"),
                    contentAlignment = Alignment.Center
                ) {
                    val motionPair = motion?.previewSelection?.let { origin ->
                        val current = selections.indexOfFirst { it.groupId == selectedGroupId && it.ungroupedOnly == ungroupedOnly }
                        val next = selections.indexOf(origin)
                        if (next < 0 || current < 0 || kotlin.math.abs(next - current) != 1) null
                        else next to current
                    }
                    val selectedIndex = selections.indexOfFirst { it.groupId == selectedGroupId && it.ungroupedOnly == ungroupedOnly }
                    val p = motion?.previewProgress ?: 0f
                    val active = when {
                        motionPair == null -> if (selected) 1f else 0f
                        selectedIndex == motionPair.second -> 1f - p
                        selectedIndex == motionPair.first -> p
                        else -> 0f
                    }
                    Surface(shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = active)) {
                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                    }
                }
            }
        }
        }
        if (onOpenMenu != null) {
            IconButton(onClick = onOpenMenu, modifier = Modifier.testTag("shelf-group-expanded-menu")) {
                Icon(Icons.Outlined.ExpandMore, stringResource(R.string.shelf_group_choose))
            }
        }
        }
    }
}
