package com.mozhi.reader.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mozhi.reader.R
import kotlinx.coroutines.launch
import kotlin.math.abs

/** One selectable item inside [MoReadWheelPickerSheet]. */
data class MoReadWheelOption(
    val value: Int,
    val label: String,
    val subtitle: String? = null
)

private val WHEEL_ITEM_HEIGHT = 48.dp
private const val WHEEL_VISIBLE_ROWS = 5
private const val WHEEL_SPACER_ROWS = WHEEL_VISIBLE_ROWS / 2

/**
 * Paper-ink bottom sheet wheel picker built with [LazyColumn] + [rememberSnapFlingBehavior].
 * Provides center selection highlight, top/bottom gradient fade, haptic tick on change,
 * and tap-to-center convenience for adjacent rows.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoReadWheelPickerSheet(
    title: String,
    options: List<MoReadWheelOption>,
    selectedValue: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    mutedColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    accentColor: Color = MaterialTheme.colorScheme.primary
) {
    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = containerColor,
        contentColor = contentColor
    ) {
        MoReadWheelPickerContent(
            title = title,
            options = options,
            selectedValue = selectedValue,
            onDismiss = onDismiss,
            onConfirm = onConfirm,
            hint = hint,
            secondaryActionLabel = secondaryActionLabel,
            onSecondaryAction = onSecondaryAction,
            containerColor = containerColor,
            contentColor = contentColor,
            mutedColor = mutedColor,
            accentColor = accentColor,
            modifier = modifier.navigationBarsPadding()
        )
    }
}

@Composable
fun MoReadWheelPickerContent(
    title: String,
    options: List<MoReadWheelOption>,
    selectedValue: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    mutedColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    accentColor: Color = MaterialTheme.colorScheme.primary
) {
    if (options.isEmpty()) return
    val initialIndex = remember(options, selectedValue) {
        options.indexOfFirst { it.value == selectedValue }.coerceAtLeast(0)
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState)
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val centerIndex by remember(options) {
        derivedStateOf {
            val layout = listState.layoutInfo
            val viewportCenter = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
            val closest = layout.visibleItemsInfo.minByOrNull { item ->
                abs((item.offset + item.size / 2) - viewportCenter)
            }
            val raw = (closest?.index ?: (initialIndex + WHEEL_SPACER_ROWS)) - WHEEL_SPACER_ROWS
            raw.coerceIn(0, options.lastIndex)
        }
    }

    var settledIndex by remember(initialIndex) { mutableIntStateOf(initialIndex) }
    var initialized by remember { mutableStateOf(false) }
    LaunchedEffect(centerIndex) {
        if (!initialized) {
            initialized = true
            settledIndex = centerIndex
            return@LaunchedEffect
        }
        if (centerIndex != settledIndex) {
            settledIndex = centerIndex
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    val currentOption = options.getOrElse(centerIndex) { options[initialIndex] }
    val activeSubtitle = currentOption.subtitle?.takeIf(String::isNotBlank) ?: hint?.takeIf(String::isNotBlank)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp)
            .padding(top = 6.dp, bottom = 20.dp)
            .testTag("wheel-picker-sheet"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(WHEEL_ITEM_HEIGHT * WHEEL_VISIBLE_ROWS)
        ) {
            // Center highlight pill
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = accentColor.copy(alpha = 0.10f),
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.24f)),
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .height(WHEEL_ITEM_HEIGHT)
            ) {}

            LazyColumn(
                state = listState,
                flingBehavior = flingBehavior,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("wheel-picker-list")
            ) {
                items(WHEEL_SPACER_ROWS) {
                    Spacer(Modifier.fillMaxWidth().height(WHEEL_ITEM_HEIGHT))
                }
                itemsIndexed(options, key = { _, opt -> opt.value }) { index, option ->
                    val distance = abs(index - centerIndex)
                    val isCenter = distance == 0
                    val itemAlpha = when (distance) {
                        0 -> 1f
                        1 -> 0.56f
                        else -> 0.26f
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(WHEEL_ITEM_HEIGHT)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                scope.launch { listState.animateScrollToItem(index) }
                            }
                            .alpha(itemAlpha)
                            .testTag("wheel-picker-item-${option.value}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = option.label,
                            style = if (isCenter) {
                                MaterialTheme.typography.titleMedium.copy(fontSize = 19.sp)
                            } else {
                                MaterialTheme.typography.bodyLarge
                            },
                            fontWeight = if (isCenter) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isCenter) contentColor else mutedColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                items(WHEEL_SPACER_ROWS) {
                    Spacer(Modifier.fillMaxWidth().height(WHEEL_ITEM_HEIGHT))
                }
            }

            // Top and bottom paper-ink fade masks
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(WHEEL_ITEM_HEIGHT * 1.4f)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(containerColor, containerColor.copy(alpha = 0f))
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(WHEEL_ITEM_HEIGHT * 1.4f)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(containerColor.copy(alpha = 0f), containerColor)
                        )
                    )
            )
        }

        if (!activeSubtitle.isNullOrBlank()) {
            Text(
                text = activeSubtitle,
                style = MaterialTheme.typography.bodySmall,
                color = mutedColor,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .testTag("wheel-picker-subtitle")
            )
        }

        if (!secondaryActionLabel.isNullOrBlank() && onSecondaryAction != null) {
            TextButton(
                onClick = onSecondaryAction,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                modifier = Modifier.testTag("wheel-picker-secondary-action")
            ) {
                Text(
                    text = secondaryActionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = accentColor
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
                modifier = Modifier.weight(1f).testTag("wheel-picker-cancel")
            ) {
                Text(stringResource(R.string.v139_wheel_cancel))
            }
            Button(
                onClick = { onConfirm(currentOption.value) },
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
                modifier = Modifier.weight(1f).testTag("wheel-picker-confirm")
            ) {
                Text(stringResource(R.string.v139_wheel_confirm), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Builds continuous shot-limit wheel options: Auto (0), Unlimited (-1), and 1..20. */
@Composable
fun shotLimitWheelOptions(): List<MoReadWheelOption> {
    val autoLabel = stringResource(R.string.v139_exec_shot_auto_short)
    val autoDesc = stringResource(R.string.v139_exec_shot_auto_desc)
    val unlimitedLabel = stringResource(R.string.v139_exec_shot_unlimited)
    val unlimitedDesc = stringResource(R.string.v139_exec_shot_unlimited_desc)
    val countLabels = (1..20).map { count ->
        MoReadWheelOption(
            value = count,
            label = stringResource(R.string.v139_exec_shot_count, count),
            subtitle = stringResource(R.string.v139_exec_shot_count_desc, count)
        )
    }
    return buildList {
        add(MoReadWheelOption(0, autoLabel, autoDesc))
        add(MoReadWheelOption(-1, unlimitedLabel, unlimitedDesc))
        addAll(countLabels)
    }
}

/** Builds concurrency wheel options: 1, 2, 3, 4. */
@Composable
fun concurrencyWheelOptions(): List<MoReadWheelOption> {
    val hint = stringResource(R.string.v139_exec_concurrency_picker_hint)
    return (1..4).map { value ->
        MoReadWheelOption(value = value, label = "$value", subtitle = hint)
    }
}

@Composable
fun ShotLimitWheelPickerSheet(
    current: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    mutedColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    accentColor: Color = MaterialTheme.colorScheme.primary
) {
    MoReadWheelPickerSheet(
        title = stringResource(R.string.v139_exec_shots_title),
        options = shotLimitWheelOptions(),
        selectedValue = current,
        onDismiss = onDismiss,
        onConfirm = onConfirm,
        containerColor = containerColor,
        contentColor = contentColor,
        mutedColor = mutedColor,
        accentColor = accentColor
    )
}

@Composable
fun ConcurrencyWheelPickerSheet(
    current: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    MoReadWheelPickerSheet(
        title = stringResource(R.string.v139_exec_concurrency_title),
        options = concurrencyWheelOptions(),
        selectedValue = current.coerceIn(1, 4),
        hint = stringResource(R.string.v139_exec_concurrency_picker_hint),
        onDismiss = onDismiss,
        onConfirm = onConfirm
    )
}
