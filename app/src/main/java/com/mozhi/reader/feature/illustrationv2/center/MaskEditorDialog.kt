package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mozhi.reader.R
import java.util.Locale

@Composable
internal fun MaskEditorDialog(
    targets: List<MaskReferenceTarget>,
    initialStrength: Float = MASK_DEFAULT_STRENGTH,
    onDismiss: () -> Unit,
    onSave: (MaskSavePayload) -> Unit
) {
    var preset by remember { mutableStateOf(MaskAspectPreset.ADAPTIVE) }
    var targetId by remember { mutableStateOf<Long?>(null) }
    val selectedTarget = targets.firstOrNull { it.id == targetId }
    val maskSize = resolveMaskDimensions(
        preset = preset,
        targetWidth = selectedTarget?.width ?: 0,
        targetHeight = selectedTarget?.height ?: 0
    )
    val gridSize = gridDimensionsFor(maskSize)
    val columns = gridSize.first
    val rows = gridSize.second
    var history by remember { mutableStateOf(MaskEditHistory.start(MaskGrid.blank(columns, rows))) }
    var brush by remember { mutableStateOf(MaskBrushSize.MEDIUM) }
    var erasing by remember { mutableStateOf(false) }
    var strength by remember { mutableStateOf(initialStrength.coerceIn(0f, 1f)) }
    var activeStroke by remember { mutableStateOf<MaskGrid?>(null) }
    var lastPoint by remember { mutableStateOf<MaskPoint?>(null) }
    val displayedGrid = activeStroke ?: history.current

    LaunchedEffect(columns, rows) {
        val current = history.current
        if (current.columns != columns || current.rows != rows) {
            history = MaskEditHistory.start(resampleGrid(current, columns, rows))
            activeStroke = null
            lastPoint = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.92f).padding(vertical = 12.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    stringResource(R.string.advanced_mask_dialog_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    stringResource(R.string.advanced_mask_dialog_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                Text(
                    stringResource(R.string.advanced_mask_ratio_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MaskChoiceChip(
                        text = stringResource(R.string.advanced_mask_ratio_adaptive),
                        selected = preset == MaskAspectPreset.ADAPTIVE,
                        onClick = { preset = MaskAspectPreset.ADAPTIVE },
                        modifier = Modifier.testTag("advanced-mask-preset-adaptive")
                    )
                    MaskChoiceChip(
                        text = stringResource(R.string.advanced_mask_ratio_square),
                        selected = preset == MaskAspectPreset.SQUARE,
                        onClick = { preset = MaskAspectPreset.SQUARE },
                        modifier = Modifier.testTag("advanced-mask-preset-1x1")
                    )
                    MaskChoiceChip(
                        text = stringResource(R.string.advanced_mask_ratio_portrait),
                        selected = preset == MaskAspectPreset.PORTRAIT_2_3,
                        onClick = { preset = MaskAspectPreset.PORTRAIT_2_3 },
                        modifier = Modifier.testTag("advanced-mask-preset-2x3")
                    )
                    MaskChoiceChip(
                        text = stringResource(R.string.advanced_mask_ratio_landscape),
                        selected = preset == MaskAspectPreset.LANDSCAPE_3_2,
                        onClick = { preset = MaskAspectPreset.LANDSCAPE_3_2 },
                        modifier = Modifier.testTag("advanced-mask-preset-3x2")
                    )
                }
                if (targets.isNotEmpty()) {
                    Text(
                        stringResource(R.string.advanced_mask_target_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MaskChoiceChip(
                            text = stringResource(R.string.advanced_mask_target_default),
                            selected = targetId == null,
                            onClick = { targetId = null },
                            modifier = Modifier.testTag("advanced-mask-target-default")
                        )
                        targets.forEach { target ->
                            val label = if (target.hasSize) {
                                stringResource(
                                    R.string.advanced_mask_target_chip,
                                    target.label, target.width, target.height
                                )
                            } else {
                                target.label
                            }
                            MaskChoiceChip(
                                text = label,
                                selected = targetId == target.id,
                                onClick = {
                                    targetId = target.id
                                    preset = MaskAspectPreset.ADAPTIVE
                                },
                                modifier = Modifier.testTag("advanced-mask-target-${target.id}")
                            )
                        }
                    }
                }
                Text(
                    stringResource(
                        R.string.advanced_mask_size_summary,
                        maskSize.width, maskSize.height, columns, rows
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("advanced-mask-size-summary")
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(maskSize.width.toFloat() / maskSize.height.toFloat())
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF111111))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                        .testTag("advanced-mask-canvas")
                        .pointerInput(columns, rows, brush, erasing) {
                            val canvasWidth = size.width.coerceAtLeast(1).toFloat()
                            val canvasHeight = size.height.coerceAtLeast(1).toFloat()
                            fun normalize(position: Offset): MaskPoint = MaskPoint(
                                x = (position.x / canvasWidth).coerceIn(0f, 1f),
                                y = (position.y / canvasHeight).coerceIn(0f, 1f)
                            )
                            awaitEachGesture {
                                var stroke: MaskGrid? = null
                                try {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    down.consume()
                                    val start = normalize(down.position)
                                    var current = paintStroke(history.current, null, start, brush, erasing)
                                    var previous = start
                                    stroke = current
                                    activeStroke = current
                                    lastPoint = start
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) break
                                        change.consume()
                                        val point = normalize(change.position)
                                        current = paintStroke(current, previous, point, brush, erasing)
                                        previous = point
                                        stroke = current
                                        activeStroke = current
                                        lastPoint = point
                                    }
                                } finally {
                                    stroke?.let { history = history.record(it) }
                                    activeStroke = null
                                    lastPoint = null
                                }
                            }
                        }
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val cols = displayedGrid.columns
                        val gridRows = displayedGrid.rows
                        val cellWidth = size.width / cols
                        val cellHeight = size.height / gridRows
                        drawRect(Color(0xFF111111))
                        displayedGrid.paintedCells.forEach { index ->
                            val row = index / cols
                            val column = index % cols
                            drawRect(
                                color = Color.White,
                                topLeft = Offset(column * cellWidth, row * cellHeight),
                                size = Size(cellWidth + 0.5f, cellHeight + 0.5f)
                            )
                        }
                        val lineColor = Color.White.copy(alpha = 0.08f)
                        for (column in 1 until cols) {
                            drawLine(
                                lineColor,
                                Offset(column * cellWidth, 0f),
                                Offset(column * cellWidth, size.height),
                                strokeWidth = 1f
                            )
                        }
                        for (row in 1 until gridRows) {
                            drawLine(
                                lineColor,
                                Offset(0f, row * cellHeight),
                                Offset(size.width, row * cellHeight),
                                strokeWidth = 1f
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        stringResource(R.string.advanced_mask_brush_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    MaskBrushSize.entries.forEach { option ->
                        val label = when (option) {
                            MaskBrushSize.THIN -> stringResource(R.string.advanced_mask_brush_thin)
                            MaskBrushSize.MEDIUM -> stringResource(R.string.advanced_mask_brush_medium)
                            MaskBrushSize.THICK -> stringResource(R.string.advanced_mask_brush_thick)
                        }
                        MaskChoiceChip(
                            text = label,
                            selected = brush == option,
                            onClick = { brush = option },
                            modifier = Modifier.testTag("advanced-mask-brush-${option.name.lowercase()}")
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    MaskChoiceChip(
                        text = stringResource(R.string.advanced_mask_mode_paint),
                        selected = !erasing,
                        onClick = { erasing = false },
                        modifier = Modifier.testTag("advanced-mask-mode-paint")
                    )
                    MaskChoiceChip(
                        text = stringResource(R.string.advanced_mask_mode_erase),
                        selected = erasing,
                        onClick = { erasing = true },
                        modifier = Modifier.testTag("advanced-mask-mode-erase")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(
                            R.string.advanced_mask_painted_summary,
                            displayedGrid.paintedCount, displayedGrid.totalCells
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        stringResource(
                            R.string.advanced_mask_strength_label,
                            String.format(Locale.US, "%.2f", strength)
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Slider(
                    value = strength,
                    onValueChange = { strength = it.coerceIn(0f, 1f) },
                    valueRange = 0f..1f,
                    modifier = Modifier.fillMaxWidth().testTag("advanced-mask-strength")
                )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TextButton(
                        onClick = {
                            history = history.undo()
                            activeStroke = null
                            lastPoint = null
                        },
                        enabled = history.canUndo,
                        modifier = Modifier.testTag("advanced-mask-undo")
                    ) {
                        Text(stringResource(R.string.advanced_mask_undo))
                    }
                    TextButton(
                        onClick = {
                            history = history.record(displayedGrid.cleared())
                            activeStroke = null
                            lastPoint = null
                        },
                        enabled = !displayedGrid.isEmpty,
                        modifier = Modifier.testTag("advanced-mask-clear-all")
                    ) {
                        Text(stringResource(R.string.advanced_mask_clear_all))
                    }
                    TextButton(
                        onClick = {
                            history = history.record(displayedGrid.filled())
                            activeStroke = null
                            lastPoint = null
                        },
                        enabled = !displayedGrid.isFull,
                        modifier = Modifier.testTag("advanced-mask-select-all")
                    ) {
                        Text(stringResource(R.string.advanced_mask_select_all))
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("advanced-mask-dismiss")
                    ) {
                        Text(stringResource(R.string.advanced_close))
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            onSave(MaskSavePayload(displayedGrid, maskSize.width, maskSize.height, strength))
                        },
                        enabled = !displayedGrid.isEmpty,
                        modifier = Modifier.testTag("advanced-mask-save")
                    ) {
                        Text(stringResource(R.string.advanced_mask_save))
                    }
                }
            }
        }
    }
}

@Composable
private fun MaskChoiceChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val background = if (selected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val foreground = if (selected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = background,
        modifier = modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = foreground,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}