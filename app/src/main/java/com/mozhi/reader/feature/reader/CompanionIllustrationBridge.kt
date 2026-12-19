package com.mozhi.reader.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R

/** 阅读助手「伴读 → 生图」的原生桥接：把当前引用或一条回复收成生图创作提示。 */

internal const val COMPANION_ILLUSTRATE_FOOTER_TAG = "companion-bubble-illustrate"
internal const val COMPANION_ILLUSTRATION_DEFAULT_HINT_CHARS = 240

private const val HINT_ELLIPSIS = "…"
private const val HINT_SENTENCE_MARKS = "。！？；.!?;…"
private const val HINT_CLAUSE_MARKS = "，,、：:"

/** 折叠空白与多余换行（含全角空格等 Unicode 分隔符），只留下适合作为生图提示的单行文本。 */
internal fun cleanCompanionIllustrationHint(text: String): String =
    text.replace("\r\n", "\n").replace(Regex("[\\s\\p{Z}]+"), " ").trim()

/** 超长时保留前 [maxHintChars] 字符；优先在标点处收尾并补省略号，避免半句截断。 */
internal fun truncateCompanionIllustrationHint(cleaned: String, maxHintChars: Int): String {
    if (maxHintChars <= 0) return ""
    if (cleaned.length <= maxHintChars) return cleaned
    val room = maxHintChars - 1
    if (room <= 0) return HINT_ELLIPSIS.take(maxHintChars)
    val head = cleaned.take(room)
    val punctuation = head.indexOfLast { it in HINT_SENTENCE_MARKS || it in HINT_CLAUSE_MARKS }
    val cut = if (punctuation > 0) punctuation + 1 else room
    return head.take(cut).trimEnd() + HINT_ELLIPSIS
}

/**
 * 用一段文本（当前引用画面或一条伴读回复）构造生图中心的选段请求。
 * 文本为空返回 null；章节由调用方透传（负值由生图中心自动落到当前章）。
 */
internal fun buildCompanionIllustrationRequest(
    bookId: Long,
    chapterIndex: Int,
    text: String,
    maxHintChars: Int = COMPANION_ILLUSTRATION_DEFAULT_HINT_CHARS
): ReaderIllustrationRequest? {
    val cleaned = cleanCompanionIllustrationHint(text)
    if (cleaned.isEmpty()) return null
    val hint = truncateCompanionIllustrationHint(cleaned, maxHintChars)
    if (hint.isEmpty()) return null
    return ReaderIllustrationRequest(
        bookId = bookId,
        chapterIndex = chapterIndex,
        passages = emptyList(),
        chapterMode = false,
        editHint = hint
    )
}

/** 只有已完成的助手纯文本回复才给「画这一幕」。 */
internal fun canIllustrateCompanionBubble(entry: ChatEntry.Bubble, isStreaming: Boolean): Boolean {
    if (entry.fromUser || entry.streaming || isStreaming) return false
    if (!entry.isLastMessagePart) return false
    val part = entry.part as? CompanionBubblePart.Text ?: return false
    return part.text.isNotBlank()
}

/** 极克制的纸墨小胶囊：小画笔 + 短文案，贴在助手气泡底部，不抢正文。 */
@Composable
internal fun CompanionIllustrateFooterAction(
    onClick: () -> Unit,
    palette: ReaderPalette,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier = modifier
            .testTag(COMPANION_ILLUSTRATE_FOOTER_TAG)
            .clip(shape)
            .clickable(onClick = onClick)
            .background(palette.glass)
            .border(1.dp, palette.glassBorder, shape)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Outlined.Brush,
            contentDescription = null,
            tint = palette.muted,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = stringResource(R.string.v135_companion_illustrate_action),
            style = MaterialTheme.typography.labelSmall,
            color = palette.muted,
            maxLines = 1
        )
    }
}

/** 气泡 footer 槽位适配：条件不满足时不占位；点击时用该条正文请求切到生图分栏。 */
@Composable
internal fun CompanionBubbleIllustrateFooter(
    entry: ChatEntry.Bubble,
    bookId: Long,
    chapterIndex: Int,
    isStreaming: Boolean,
    palette: ReaderPalette,
    onIllustrate: (ReaderIllustrationRequest) -> Unit
) {
    if (!canIllustrateCompanionBubble(entry, isStreaming)) return
    val text = (entry.part as? CompanionBubblePart.Text)?.text.orEmpty()
    CompanionIllustrateFooterAction(
        onClick = {
            buildCompanionIllustrationRequest(bookId, chapterIndex, text)?.let(onIllustrate)
        },
        palette = palette,
        modifier = Modifier.padding(top = 4.dp)
    )
}