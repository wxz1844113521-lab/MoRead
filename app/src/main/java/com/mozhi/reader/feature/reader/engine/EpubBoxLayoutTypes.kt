package com.mozhi.reader.feature.reader.engine

import com.mozhi.reader.core.datastore.ReaderSyntaxFont
import com.mozhi.reader.core.datastore.ReaderSyntaxHighlighter
import com.mozhi.reader.core.datastore.ReaderSyntaxRule
import com.mozhi.reader.core.datastore.ReaderSyntaxStyleSpan
import com.mozhi.reader.core.datastore.PublisherStyleMode
import com.mozhi.reader.core.library.EpubBackgroundSizeMode
import com.mozhi.reader.core.library.EpubComputedStyle
import com.mozhi.reader.core.library.EpubFloat
import com.mozhi.reader.core.library.EpubLayoutBlock
import com.mozhi.reader.core.library.EpubLayoutBlockKind
import com.mozhi.reader.core.library.EpubLayoutChapterBundle
import com.mozhi.reader.core.library.EpubLayoutMode
import com.mozhi.reader.core.library.EpubTextAlign
import com.mozhi.reader.core.library.EpubVerticalAlign
import kotlin.math.max
import kotlin.math.min

internal data class BlockGeometry(
    val left: Float,
    val right: Float,
    val boxLeft: Float,
    val boxRight: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(1f)
}

internal data class BlockContext(
    val block: EpubLayoutBlock,
    val parents: List<EpubLayoutBlock>
)

internal data class ResolvedLineMetrics(
    val ascent: Float,
    val textHeight: Float,
    val lineStep: Float,
    val rubyBaseline: Float?
)
