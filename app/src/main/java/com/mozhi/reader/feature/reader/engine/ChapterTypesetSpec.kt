package com.mozhi.reader.feature.reader.engine

import com.mozhi.reader.core.datastore.ReaderSyntaxFont
import com.mozhi.reader.core.datastore.ReaderSyntaxHighlighter
import com.mozhi.reader.core.datastore.ReaderSyntaxRule
import com.mozhi.reader.core.datastore.ReaderSyntaxStyleSpan
import com.mozhi.reader.core.datastore.PublisherStyleMode
import com.mozhi.reader.core.library.EpubComputedStyle
import com.mozhi.reader.core.library.EpubFloat
import com.mozhi.reader.core.library.EpubLayoutBlock
import com.mozhi.reader.core.library.EpubLayoutBlockKind
import com.mozhi.reader.core.library.EpubLayoutChapterBundle
import com.mozhi.reader.core.library.EpubTextAlign
import com.mozhi.reader.core.library.EpubVerticalAlign
import com.mozhi.reader.feature.reader.engine.epub.EpubTypesetterV2
import kotlin.math.max
import kotlin.math.min

/**
 * Layout parameters in pixels, resolved by the render layer from `ReaderSettings` + density.
 */
data class TypesetSpec(
    val visibleWidth: Float,
    val visibleHeight: Float,
    /** Baseline-to-baseline advance for content lines: fontSize × lineHeight setting. */
    val contentLineStep: Float,
    val titleLineStep: Float,
    val paragraphSpacing: Float,
    /**
     * 源文空行贡献的段间隙，与 [paragraphSpacing] 取较大者结算。空行不再占一整行正文
     * 高度——否则「空行分段」的 TXT 会有一个拿不掉的地板（整行 + 两次段距），用户拖
     * 段距滑杆几乎看不出变化。取 max 也让连续空行天然折叠成一份。
     */
    val blankLineSpacing: Float,
    val titleTopSpacing: Float,
    val titleBottomSpacing: Float,
    val syntaxHighlightRules: List<ReaderSyntaxRule> = emptyList(),
    val indentCharCount: Float = 2f,
    val justifyContent: Boolean = true,
    val bottomAlign: Boolean = true,
    val contentFontSizePx: Float = contentLineStep,
    val titleFontSizePx: Float = titleLineStep,
    /** A reader-selected custom paper is the canvas; publisher root backgrounds must not cover it. */
    val preferReaderBackground: Boolean = false,
    val publisherStyleMode: PublisherStyleMode = PublisherStyleMode.SMART,
    val themeBackgroundArgb: Int = 0xFFFFFFFF.toInt(),
    val themeTextArgb: Int = 0xFF202020.toInt(),
    val darkTheme: Boolean = false,
    /** 特殊页拿回普通页为页眉、页脚预留的纵向空间。 */
    val immersiveExtraTopPx: Float = 0f,
    val immersiveExtraBottomPx: Float = 0f,
    val wordGlosses: Map<String, com.mozhi.reader.core.dictionary.WordGloss> = emptyMap(),
    val glossColorArgb: Int = 0xff847561.toInt(),
    val paragraphTranslations: List<com.mozhi.reader.core.dictionary.ParagraphTranslation> = emptyList(),
    /** 排进段落之间的插图（读者生成的、伴读配的）；不占原文坐标。 */
    val embeddedArt: List<EmbeddedArt> = emptyList(),
    val readerTitleAlignment: com.mozhi.reader.core.datastore.ReaderTitleAlignment = com.mozhi.reader.core.datastore.ReaderTitleAlignment.START,
    val readerTitleInset: Float = 0f,
    val readerTitlePadding: Float = 0f,
    val publisherTitleFontSizePx: Float = titleFontSizePx,
    val publisherTitleLineStep: Float = titleLineStep,
    val publisherTitleTopSpacing: Float = titleTopSpacing,
    val publisherTitleBottomSpacing: Float = titleBottomSpacing
)

/** 「段首缩进」滑杆的出厂值，也是把原书缩进折算成用户比例时的基准。 */
const val DEFAULT_FIRST_LINE_INDENT_CHARS = 2f

/**
 * 段首缩进归属。凡是 CSS 写过 `text-indent` 的书（含 `body { text-indent: 0 }`——该属性会继承，
 * 一条声明就让每个段落都算「已声明」），原先一律由原书说了算，用户的滑杆就是死的。
 *
 * - 原书优先：完全按声明排。
 * - 智能（默认）：与行距、段距同一套语义，把原书缩进按用户比例缩放，既跟着滑杆走，
 *   又保留原书「引文比正文缩得多」这类相对差别；原书声明为 0 时无从缩放，直接用用户值。
 * - 接管排版：首行缩进整个交给用户。
 *
 * 悬挂缩进（负值）是结构而非装饰：诗歌、列表、对话体靠它对齐，任何模式都原样保留。
 */
fun resolveFirstLineIndent(
    publisherIndentPx: Float?,
    userIndentChars: Float,
    indentColumnWidthPx: Float,
    publisherStyleMode: PublisherStyleMode,
    isHeading: Boolean = false
): Float {
    // 标题没有「段首缩进」这回事：用户滑杆只管正文，标题只可能保留原书自己的缩进。
    val userIndentPx = if (isHeading) 0f else userIndentChars * indentColumnWidthPx
    return when {
        publisherIndentPx == null -> userIndentPx
        publisherIndentPx < 0f -> publisherIndentPx
        publisherStyleMode == PublisherStyleMode.RESPECT -> publisherIndentPx
        publisherStyleMode == PublisherStyleMode.TAKE_OVER || publisherIndentPx == 0f -> userIndentPx
        else -> publisherIndentPx * (userIndentChars / DEFAULT_FIRST_LINE_INDENT_CHARS)
    }
}
