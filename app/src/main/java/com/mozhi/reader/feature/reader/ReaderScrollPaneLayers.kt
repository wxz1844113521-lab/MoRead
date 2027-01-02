package com.mozhi.reader.feature.reader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.tween
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.magnifier
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.mozhi.reader.ai.prompt.SelectionAiAction
import com.mozhi.reader.core.datastore.ReaderSettings
import com.mozhi.reader.core.datastore.tapSentenceReadingEnabled
import com.mozhi.reader.feature.reader.engine.ChapterStrip
import com.mozhi.reader.feature.reader.engine.TransientHighlightSpan
import com.mozhi.reader.feature.reader.engine.ReaderAnnotationMark
import com.mozhi.reader.feature.reader.engine.ReaderIllustrationMark
import com.mozhi.reader.feature.reader.engine.ReaderNovelPlaceMark
import com.mozhi.reader.feature.reader.engine.ReaderNovelQuoteMark
import com.mozhi.reader.feature.reader.engine.ReaderPageLink
import com.mozhi.reader.feature.reader.engine.ReaderContentController
import com.mozhi.reader.feature.reader.engine.ReaderPageImage
import com.mozhi.reader.feature.reader.engine.imageAt
import com.mozhi.reader.feature.reader.engine.linkAt
import com.mozhi.reader.feature.reader.engine.translationAt
import com.mozhi.reader.feature.reader.engine.ReaderParagraphTranslation
import com.mozhi.reader.feature.reader.engine.ReaderVisibleReadSnapshot
import com.mozhi.reader.feature.reader.engine.frameToPhysical
import com.mozhi.reader.feature.reader.engine.selectionRects
import com.mozhi.reader.feature.reader.render.ReaderPageStyle
import kotlin.math.abs
import kotlinx.coroutines.launch

@Composable
internal fun ScrollPaneClockBatteryEffect(context: Context, holder: ScrollPaneHolder, onChanged: () -> Unit) {
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                if (intent == null) return
                val changed = when (intent.action) {
                    Intent.ACTION_TIME_TICK -> holder.updateTime()
                    Intent.ACTION_BATTERY_CHANGED -> holder.updateBattery(intent)
                    else -> false
                }
                if (changed) onChanged()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        val sticky = context.registerReceiver(receiver, filter)
        if (sticky != null) holder.updateBattery(sticky)
        onDispose { context.unregisterReceiver(receiver) }
    }
}

@Composable
internal fun ScrollPaneBackgroundLayer(backgroundVersion: () -> Int, holder: ScrollPaneHolder) {
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { }
                .drawBehind {
                    backgroundVersion()
                    holder.drawBackground(
                        drawContext.canvas.nativeCanvas,
                        size.width,
                        size.height
                    )
                }
        )
}

@Composable
internal fun ScrollPaneDialogueCompanionEffect(
    holder: ScrollPaneHolder,
    binding: DialogueCompanionUiBinding?,
    frameTick: Int
) {
    val activeBinding = binding ?: return
    val mode = activeBinding.snapshot.mode
    val pageMode = activeBinding.snapshot.pageMode
    val fraction = activeBinding.snapshot.scrollLineFraction
    val latestBinding by androidx.compose.runtime.rememberUpdatedState(activeBinding)
    val unitsKey = activeBinding.chapterUnits
    val latestFrameTick by androidx.compose.runtime.rememberUpdatedState(frameTick)
    LaunchedEffect(mode, pageMode, fraction, unitsKey) {
        if (mode == com.mozhi.reader.core.speech.DialogueCompanionMode.OFF) return@LaunchedEffect
        var lastChapters: List<Int> = emptyList()
        androidx.compose.runtime.snapshotFlow { holder.anchorY to latestFrameTick }
            .collect {
                val chapters = holder.visibleChapterIndices()
                if (chapters != lastChapters) {
                    lastChapters = chapters
                    chapters.forEach(latestBinding.onEnsureChapter)
                }
                if (!latestBinding.snapshot.showReadingLine) return@collect
                val lineY = holder.viewHeight * fraction
                val visible = mutableListOf<CompanionVisibleDialogue>()
                chapters.forEach { chapter ->
                    val units = latestBinding.unitsForChapter(chapter)
                    if (units.isEmpty()) return@forEach
                    holder.visibleViewportPages(chapter).forEach { vPage ->
                        val pageStart = vPage.page.chapterPosition
                        val pageEnd = pageStart + vPage.page.charLength
                        if (vPage.page.charLength <= 0) return@forEach
                        units.forEach { unit ->
                            if (unit.endOffset <= pageStart || unit.startOffset >= pageEnd) return@forEach
                            var minTop = Float.POSITIVE_INFINITY
                            var maxBottom = Float.NEGATIVE_INFINITY
                            unit.spanRanges.forEach { range ->
                                vPage.page.selectionRects(range).forEach { raw ->
                                    val rect = vPage.page.frameToPhysical(raw)
                                    val top = vPage.origin.y + rect.top
                                    val bottom = vPage.origin.y + rect.bottom
                                    if (bottom > holder.contentTop && top < holder.contentBottom) {
                                        if (top < minTop) minTop = top
                                        if (bottom > maxBottom) maxBottom = bottom
                                    }
                                }
                            }
                            if (minTop.isFinite() && maxBottom.isFinite()) {
                                visible += CompanionVisibleDialogue(unit, minTop, maxBottom)
                            }
                        }
                    }
                }
                latestBinding.onScrollEvaluated(visible, lineY, holder.isAtScrollBottom())
                kotlinx.coroutines.delay(65L)
            }
    }
}

internal fun DialogueCompanionUiBinding.hitTestAndTapScroll(
    holder: ScrollPaneHolder,
    position: Offset
): Boolean {
    if (!snapshot.showDottedUnderlines) return false
    val (chapter, offset) = holder.textOffsetAt(position) ?: return false
    val hitUnit = unitsForChapter(chapter).firstOrNull { it.containsOffset(offset) } ?: return false
    val contextUnits = DialogueCompanionPolicy.deduplicateSharedAudioUnits(
        holder.visibleChapterIndices().flatMap { ch ->
            holder.visibleViewportPages(ch).flatMap { vp -> unitsIntersectingPage(ch, vp.page) }
        }
    )
    onUnitTapped(hitUnit, contextUnits)
    return true
}

internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawScrollDialogueCompanion(
    holder: ScrollPaneHolder,
    binding: DialogueCompanionUiBinding?,
    palette: ReaderPalette
) {
    val active = binding?.takeIf { it.snapshot.showDottedUnderlines } ?: return
    holder.visibleChapterIndices().forEach { chapter ->
        val units = active.unitsForChapter(chapter)
        if (units.isEmpty()) return@forEach
        holder.visibleViewportPages(chapter).forEach { vp ->
            drawPageDialogueUnderlines(
                page = vp.page,
                origin = vp.origin,
                units = units,
                activeUnitId = active.snapshot.activeUnitId,
                palette = palette,
                clipTop = holder.contentTop,
                clipBottom = holder.contentBottom
            )
        }
    }
}
