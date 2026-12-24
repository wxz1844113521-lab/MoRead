package com.mozhi.reader.feature.reader.stage

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.mozhi.reader.R
import com.mozhi.reader.core.novel.VnIllustrationAct
import com.mozhi.reader.core.stage.BeatKind
import com.mozhi.reader.core.stage.StageChapter
import com.mozhi.reader.feature.reader.novelvn.VnIllustrationActsList
import com.mozhi.reader.ui.components.MoReadSegmented
import com.mozhi.reader.ui.theme.MoReadSpacing

/**
 * Unified Stage backlog drawer content fusing two tabs without adding extra icons to the top bar:
 * - Tab 0: "By Scene" film-strip cards from chapter images / illustrations.
 * - Tab 1: "Script Log" line-by-line history with speaker seals, emotions, and directions.
 */
@Composable
internal fun StageBacklogContent(
    chapter: StageChapter,
    upTo: Int,
    current: Int,
    palette: StagePalette,
    fonts: StageFonts,
    initialTab: Int = 1,
    onJump: (Int) -> Unit
) {
    var tab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    val rows = remember(chapter.script, upTo) {
        chapter.beats.withIndex().filter { (i, beat) ->
            i <= upTo && beat.kind != BeatKind.BREAK && beat.kind != BeatKind.IMAGE && beat.kind != BeatKind.TITLE && beat.text.isNotBlank()
        }
    }
    val acts = remember(chapter.script) {
        val out = mutableListOf<VnIllustrationAct>()
        val seen = mutableSetOf<String>()
        chapter.beats.forEachIndexed { i, beat ->
            val path = beat.image?.path?.takeIf(String::isNotBlank) ?: return@forEachIndexed
            if (!seen.add(path)) return@forEachIndexed
            val nearbyText = chapter.beats.drop(i).firstOrNull { it.kind != BeatKind.IMAGE && it.text.isNotBlank() }?.text
                ?: beat.image?.caption.orEmpty()
            out += VnIllustrationAct(
                actIndex = out.size + 1,
                imagePath = path,
                anchorBeatIndex = i,
                charOffset = beat.range?.start ?: 0,
                excerpt = nearbyText.trim().replace('\n', ' ').take(58)
            )
        }
        out
    }
    val names = remember(chapter.script) { chapter.script.names.toSet() }
    val list = rememberLazyListState()
    LaunchedEffect(rows, tab) {
        if (tab == 1) {
            val target = rows.indexOfFirst { it.index >= current }.takeIf { it >= 0 } ?: rows.lastIndex
            if (target > 2) list.scrollToItem(target - 2)
        }
    }
    val tabLabels = listOf(
        stringResource(R.string.sw3_backlog_tab_acts),
        stringResource(R.string.sw3_backlog_tab_log)
    )
    Column(Modifier.fillMaxWidth().fillMaxHeight(0.72f)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = MoReadSpacing.xl, vertical = MoReadSpacing.xs),
            verticalAlignment = Alignment.Bottom
        ) {
            Text(
                stringResource(R.string.stage_backlog_title),
                color = palette.ink,
                fontFamily = fonts.brush ?: fonts.body,
                fontSize = if (fonts.brush != null) 22.sp else 18.sp,
                fontWeight = if (fonts.brush != null) FontWeight.Normal else FontWeight.SemiBold
            )
            Text(
                stringResource(R.string.stage_backlog_hint),
                color = palette.inkSoft,
                fontFamily = fonts.body,
                fontSize = 11.5.sp,
                letterSpacing = 0.06.em,
                modifier = Modifier.padding(start = MoReadSpacing.m, bottom = 3.dp)
            )
        }
        Text(
            chapter.script.title,
            color = palette.inkFaint,
            fontFamily = fonts.body,
            fontSize = 11.sp,
            letterSpacing = 0.14.em,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = MoReadSpacing.xl).padding(bottom = MoReadSpacing.xs)
        )
        MoReadSegmented(
            options = listOf(0, 1),
            selected = tab,
            onSelect = { tab = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MoReadSpacing.l, vertical = MoReadSpacing.xs)
                .testTag("stage-backlog-tabs")
        ) { tabLabels[it] }

        if (tab == 0) {
            VnIllustrationActsList(
                acts = acts,
                currentBeatIndex = current,
                onJump = onJump,
                accentColor = palette.accent,
                inkColor = palette.ink,
                softInkColor = palette.inkSoft
            )
        } else {
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = MoReadSpacing.m, vertical = MoReadSpacing.s)
            ) {
                items(rows, key = { it.index }) { (i, beat) ->
                    val speaker = beat.speaker
                    val who = speaker?.label ?: beat.item?.sender ?: beat.item?.author
                    val whoColor = when {
                        speaker?.unknown == true -> palette.inkSoft
                        speaker?.isProtagonist == true -> palette.accent
                        who != null -> palette.roleColor(who)
                        else -> palette.inkSoft
                    }
                    val soft = beat.kind == BeatKind.THOUGHT || beat.kind == BeatKind.NOTE
                    val noteTag = listOfNotNull(
                        beat.face?.takeIf(String::isNotBlank),
                        beat.instruction?.takeIf(String::isNotBlank)
                    ).joinToString(" · ")
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (i == current) palette.accentSoft else Color.Transparent)
                            .clickable { onJump(i) }
                            .padding(horizontal = MoReadSpacing.m, vertical = MoReadSpacing.s + 1.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            Modifier
                                .padding(top = 3.dp)
                                .size(width = 2.dp, height = 16.dp)
                                .background(if (i == current) palette.accent else Color.Transparent)
                        )
                        Spacer(Modifier.size(MoReadSpacing.s))
                        Column(Modifier.weight(1f)) {
                            if (!who.isNullOrBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 3.dp)) {
                                    if (speaker != null) {
                                        StageSeal(
                                            text = if (speaker.unknown) "?" else sealText(speaker.label, speaker.label in names),
                                            color = whoColor,
                                            paper = palette.slip,
                                            fonts = fonts,
                                            size = 15.dp,
                                            stamp = false,
                                            key = speaker.label,
                                            outline = speaker.unknown
                                        )
                                        Spacer(Modifier.size(6.dp))
                                    }
                                    Text(who, color = whoColor, fontFamily = fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 11.5.sp, letterSpacing = 0.08.em)
                                    if (noteTag.isNotEmpty()) {
                                        Text(
                                            " · $noteTag",
                                            color = palette.inkFaint,
                                            fontFamily = fonts.body,
                                            fontSize = 10.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            Text(
                                beat.text,
                                color = if (soft) palette.inkSoft else palette.ink,
                                fontFamily = fonts.body,
                                fontSize = 14.sp,
                                lineHeight = 1.7.em,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
