package com.mozhi.reader.core.novel

/**
 * 正文叠加层所需的纯数据投影（移植自 CicaTavern 的 markedText，AGPL-3.0）。
 * 所有坐标都是原始 chapter body 的 UTF-16 下标，end 为开区间；前端负责转换显示坐标与排版。
 */
data class NovelStageQuoteAnchor(
    val paragraphNo: Int,
    val quoteIndex: Int,
    val startCharOffset: Int,
    val endCharOffset: Int,
    val speaker: String,
    val face: String
)

/** 地点行插在段落之前，所以 start/end 都落在段首；不是替换原文。 */
data class NovelStagePlaceAnchor(
    val paragraphNo: Int,
    val startCharOffset: Int,
    val endCharOffset: Int,
    val place: String,
    val time: String
)

data class NovelStageCgAnchor(
    val paragraphNo: Int,
    val startCharOffset: Int,
    val endCharOffset: Int,
    val description: String,
    val illustrationId: Long?
)

/** 背景/立绘只按书名索引；图库中的图片行仍由 illustrationId 找到。 */
data class NovelStageArtwork(
    val kind: String,
    val name: String,
    val illustrationId: Long
)

data class NovelStagePresentation(
    val chapterIndex: Int,
    val paragraphs: List<NovelChapterParagraph>,
    val quotes: List<NovelStageQuoteAnchor>,
    val places: List<NovelStagePlaceAnchor>,
    val cg: NovelStageCgAnchor?,
    val artworks: List<NovelStageArtwork>,
    val cast: List<NovelCastMark>
) {
    companion object {
        /**
         * 只根据正文与整理结果计算位置，不读数据库、不请求网络、不依赖排版器。
         * 越界或对不上的模型标记静默跳过；引号内嵌套引号按 Cica 的最外层规则只算一句。
         */
        fun resolve(
            chapterIndex: Int,
            body: String,
            title: String,
            marks: NovelMarkResult,
            cgIllustrationId: Long? = null,
            artworks: List<NovelStageArtwork> = emptyList()
        ): NovelStagePresentation {
            val paragraphs = NovelChapterText.paragraphs(body, title)
            val quotes = mutableListOf<NovelStageQuoteAnchor>()
            for ((paragraphNo, said) in marks.lines.toSortedMap()) {
                val paragraph = paragraphs.getOrNull(paragraphNo - 1) ?: continue
                val ranges = NovelChapterText.quoteRanges(paragraph.text)
                ranges.forEachIndexed { quoteIndex, range ->
                    val mark = said.getOrNull(quoteIndex) ?: return@forEachIndexed
                    quotes += NovelStageQuoteAnchor(
                        paragraphNo = paragraphNo,
                        quoteIndex = quoteIndex,
                        startCharOffset = paragraph.start + range.first,
                        endCharOffset = paragraph.start + range.last + 1,
                        speaker = NovelCastMarks.canonicalName(marks, mark.who),
                        face = mark.face
                    )
                }
            }
            val places = marks.places.mapNotNull { mark ->
                val paragraph = paragraphs.getOrNull(mark.paragraphNo - 1) ?: return@mapNotNull null
                NovelStagePlaceAnchor(
                    paragraphNo = mark.paragraphNo,
                    startCharOffset = paragraph.start,
                    endCharOffset = paragraph.start,
                    place = mark.place,
                    time = mark.time
                )
            }.sortedBy { it.startCharOffset }
            val cg = marks.cg?.let { mark ->
                val paragraph = paragraphs.getOrNull(mark.paragraphNo - 1) ?: return@let null
                NovelStageCgAnchor(
                    paragraphNo = mark.paragraphNo,
                    startCharOffset = paragraph.start,
                    endCharOffset = paragraph.end,
                    description = mark.description,
                    illustrationId = cgIllustrationId
                )
            }
            return NovelStagePresentation(
                chapterIndex = chapterIndex,
                paragraphs = paragraphs,
                quotes = quotes,
                places = places,
                cg = cg,
                artworks = artworks.distinctBy { it.kind to it.name },
                cast = marks.cast
            )
        }
    }
}
