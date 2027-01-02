package com.mozhi.reader.feature.reader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import androidx.compose.foundation.magnifier
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.mozhi.reader.ai.prompt.SelectionAiAction
import com.mozhi.reader.core.datastore.PageTurnAnimation
import com.mozhi.reader.core.datastore.ReaderFont
import com.mozhi.reader.core.datastore.ReaderSettings
import com.mozhi.reader.core.datastore.tapSentenceReadingEnabled
import com.mozhi.reader.feature.reader.engine.TransientHighlightSpan
import com.mozhi.reader.feature.reader.engine.ReaderAnnotationMark
import com.mozhi.reader.feature.reader.engine.ReaderIllustrationMark
import com.mozhi.reader.feature.reader.engine.ReaderNovelPlaceMark
import com.mozhi.reader.feature.reader.engine.ReaderNovelQuoteMark
import com.mozhi.reader.feature.reader.engine.ReaderPageLink
import com.mozhi.reader.feature.reader.engine.ReaderContentController
import com.mozhi.reader.feature.reader.engine.RenderPage
import com.mozhi.reader.feature.reader.engine.ReaderPageImage
import com.mozhi.reader.feature.reader.engine.imageAt
import com.mozhi.reader.feature.reader.engine.linkAt
import com.mozhi.reader.feature.reader.engine.ReaderVisibleReadSnapshot
import com.mozhi.reader.feature.reader.engine.isVertical
import com.mozhi.reader.feature.reader.engine.translationAt
import com.mozhi.reader.feature.reader.engine.ReaderParagraphTranslation
import com.mozhi.reader.feature.reader.render.ReaderPageStyle
import com.mozhi.reader.feature.reader.render.SpreadGeometry
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun PaneClockBatteryEffect(context: Context, holder: ReaderPaneHolder, onChanged: () -> Unit) {
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                val changed = when (intent?.action) {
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
internal fun PaneBackgroundLayer(backgroundVersion: () -> Int, holder: ReaderPaneHolder) {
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
internal fun PaneDialogueCompanionEffect(
    holder: ReaderPaneHolder,
    binding: DialogueCompanionUiBinding?,
    frameTick: Int
) {
    val activeBinding = binding ?: return
    val mode = activeBinding.snapshot.mode
    val pageMode = activeBinding.snapshot.pageMode
    val pages = holder.visiblePages()
    val pageKey = pages.joinToString("|") { (laid, _) ->
        "${laid.chapterIndex}:${laid.pageIndex}:${laid.page.chapterPosition}"
    }
    val unitsOnPage = DialogueCompanionPolicy.deduplicateSharedAudioUnits(
        pages.flatMap { (laid, _) -> activeBinding.unitsIntersectingPage(laid.chapterIndex, laid.page) }
    )
    val unitSignature = unitsOnPage.joinToString(",") { it.id }
    val latestBinding by androidx.compose.runtime.rememberUpdatedState(activeBinding)
    LaunchedEffect(mode, pageMode, pageKey, unitSignature) {
        if (mode == com.mozhi.reader.core.speech.DialogueCompanionMode.AUTO_FOLLOW &&
            pageMode == com.mozhi.reader.core.datastore.PageMode.PAGINATED &&
            pageKey.isNotEmpty()
        ) {
            pages.map { it.first.chapterIndex }.distinct().forEach(latestBinding.onEnsureChapter)
            latestBinding.onPageEntered(pageKey, unitsOnPage)
        }
    }
}

internal fun DialogueCompanionUiBinding.hitTestAndTapPaged(
    holder: ReaderPaneHolder,
    position: Offset
): Boolean {
    if (!snapshot.showDottedUnderlines) return false
    val (chapter, offset) = holder.textOffsetAt(position) ?: return false
    val hitUnit = unitsForChapter(chapter).firstOrNull { it.containsOffset(offset) } ?: return false
    val pageUnits = DialogueCompanionPolicy.deduplicateSharedAudioUnits(
        holder.visiblePages().flatMap { (laid, _) -> unitsIntersectingPage(laid.chapterIndex, laid.page) }
    )
    onUnitTapped(hitUnit, pageUnits)
    return true
}

internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPagedDialogueCompanion(
    holder: ReaderPaneHolder,
    binding: DialogueCompanionUiBinding?,
    palette: ReaderPalette
) {
    val active = binding?.takeIf { it.snapshot.showDottedUnderlines } ?: return
    holder.visiblePages().forEach { (laid, origin) ->
        drawPageDialogueUnderlines(
            page = laid.page,
            origin = origin,
            units = active.unitsForChapter(laid.chapterIndex),
            activeUnitId = active.snapshot.activeUnitId,
            palette = palette
        )
    }
}
