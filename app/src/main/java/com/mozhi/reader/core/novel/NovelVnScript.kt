package com.mozhi.reader.core.novel

/**
 * 独立「视觉小说模式」的单拍演出条目（照原文逐段/逐句保留，绝不改写原文）。
 */
data class NovelVnBeat(
    val index: Int,
    val paragraphNo: Int,
    val charStart: Int,
    val charEnd: Int,
    val text: String,
    val speaker: String? = null,
    val face: String = "",
    val place: String = "",
    val time: String = "",
    val backgroundPath: String? = null,
    val spritePath: String? = null,
    val isSpeakerActive: Boolean = false,
    val cgPath: String? = null,
    val cgDescription: String? = null,
    val actors: List<NovelVnActor> = emptyList()
)

object NovelVnScript {

    /**
     * 将一章原文 + 整理标记 + 背景/立绘/CG 资源路径编译成可逐拍点击推进的视觉小说时间线。
     * 即使该章尚未完成 AI 整理，也会以干净旁白段降级展示，确保任何章都能顺畅阅读。
     */
    fun compile(
        chapterIndex: Int,
        chapterTitle: String,
        body: String,
        presentation: NovelStagePresentation?,
        backgroundPaths: Map<String, String> = emptyMap(),
        spritePaths: Map<String, String> = emptyMap(),
        cgPath: String? = null
    ): List<NovelVnBeat> {
        val paragraphs = presentation?.paragraphs ?: NovelChapterText.paragraphs(body, chapterTitle)
        if (paragraphs.isEmpty()) return emptyList()

        val placesByParagraph = presentation?.places?.associateBy { it.paragraphNo }.orEmpty()
        val quotesByParagraph = presentation?.quotes?.groupBy { it.paragraphNo }.orEmpty()
        val cg = presentation?.cg

        var activePlace = ""
        var activeTime = ""
        var activeBgPath: String? = null
        var lingerSpritePath: String? = null
        var lingerSteps = 0

        val out = mutableListOf<NovelVnBeat>()
        for (paragraph in paragraphs) {
            placesByParagraph[paragraph.paragraphNo]?.let { p ->
                val placeChanged = p.place != activePlace
                activePlace = p.place
                activeTime = p.time
                activeBgPath = backgroundPaths[p.place]
                if (placeChanged) {
                    lingerSpritePath = null
                    lingerSteps = 0
                }
            }

            val paraCgPath = if (cg != null && cg.paragraphNo == paragraph.paragraphNo) cgPath else null
            val paraCgDesc = if (cg != null && cg.paragraphNo == paragraph.paragraphNo) cg.description else null
            val paraQuotes = quotesByParagraph[paragraph.paragraphNo].orEmpty()

            if (paraQuotes.size <= 1) {
                val quote = paraQuotes.firstOrNull()
                val speaker = quote?.speaker?.takeIf(String::isNotBlank)
                val sprite = speaker?.let { spritePaths[it] }
                if (speaker != null) {
                    lingerSpritePath = sprite
                    lingerSteps = 0
                } else {
                    lingerSteps++
                    if (lingerSteps > 3) lingerSpritePath = null
                }
                out += NovelVnBeat(
                    index = out.size,
                    paragraphNo = paragraph.paragraphNo,
                    charStart = paragraph.start,
                    charEnd = paragraph.end,
                    text = paragraph.text,
                    speaker = speaker,
                    face = quote?.face.orEmpty(),
                    place = activePlace,
                    time = activeTime,
                    backgroundPath = activeBgPath,
                    spritePath = sprite ?: lingerSpritePath,
                    isSpeakerActive = speaker != null && sprite != null,
                    cgPath = paraCgPath,
                    cgDescription = paraCgDesc
                )
            } else {
                // 一段内出现多句不同说话人对白时，按引号边界切成连贯几拍，确保每句切出正确说话人立绘，
                // 同时所有分段拼接起来的原文与原始正文一字不差。
                val splitOffsets = paraQuotes
                    .map { (it.startCharOffset - paragraph.start).coerceIn(0, paragraph.text.length) }
                    .filter { it > 0 }
                    .distinct()
                    .sorted()
                val boundaries = buildList {
                    add(0)
                    addAll(splitOffsets)
                    add(paragraph.text.length)
                }.distinct()

                for (i in 0 until boundaries.lastIndex) {
                    val localStart = boundaries[i]
                    val localEnd = boundaries[i + 1]
                    if (localEnd <= localStart) continue
                    val chunkText = paragraph.text.substring(localStart, localEnd)
                    if (chunkText.isBlank()) continue
                    val absStart = paragraph.start + localStart
                    val absEnd = paragraph.start + localEnd
                    val matchingQuote = paraQuotes.firstOrNull {
                        it.startCharOffset >= absStart && it.startCharOffset < absEnd
                    } ?: if (i == 0) paraQuotes.firstOrNull() else null
                    val speaker = matchingQuote?.speaker?.takeIf(String::isNotBlank)
                    val sprite = speaker?.let { spritePaths[it] }
                    if (speaker != null) {
                        lingerSpritePath = sprite
                        lingerSteps = 0
                    } else {
                        lingerSteps++
                        if (lingerSteps > 3) lingerSpritePath = null
                    }
                    out += NovelVnBeat(
                        index = out.size,
                        paragraphNo = paragraph.paragraphNo,
                        charStart = absStart,
                        charEnd = absEnd,
                        text = chunkText,
                        speaker = speaker,
                        face = matchingQuote?.face.orEmpty(),
                        place = activePlace,
                        time = activeTime,
                        backgroundPath = activeBgPath,
                        spritePath = sprite ?: lingerSpritePath,
                        isSpeakerActive = speaker != null && sprite != null,
                        cgPath = if (i == 0) paraCgPath else null,
                        cgDescription = if (i == 0) paraCgDesc else null
                    )
                }
            }
        }
        return attachVnActors(out)
    }

    /** 根据进入视觉小说模式时的原始正文偏移，定位到包含该偏移的那一拍。 */
    fun beatIndexForOffset(beats: List<NovelVnBeat>, charOffset: Int): Int {
        if (beats.isEmpty() || charOffset <= 0) return 0
        val idx = beats.indexOfFirst { it.charEnd > charOffset }
        return if (idx < 0) beats.lastIndex else idx
    }
}
