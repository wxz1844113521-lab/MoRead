package com.mozhi.reader.core.novel

/**
 * Lightweight descriptor of an already-generated chapter illustration reused inside the fullscreen
 * stage so the stage never triggers duplicate paid image generation.
 */
data class ChapterIllustrationAnchor(
    val id: Long,
    val imagePath: String,
    val charOffset: Int?,
    val sourceText: String = "",
    val createdAt: Long = 0L
)

/** A film-strip chapter act derived from a reused chapter illustration. */
data class VnIllustrationAct(
    val actIndex: Int,
    val imagePath: String,
    val anchorBeatIndex: Int,
    val charOffset: Int,
    val excerpt: String
)

/**
 * Zero-cost reuse of existing chapter illustrations inside the fullscreen stage:
 * - Matches each adopted reader illustration to its closest beat by UTF-16 offset.
 * - Fills missing beat backgrounds/CGs in forward reading order without overwriting dedicated VN art.
 * - Builds deduplicated "By Scene" acts for the backlog drawer's film-strip tab.
 */
object NovelVnIllustrationReuser {

    fun applyToBeats(
        beats: List<NovelVnBeat>,
        illustrations: List<ChapterIllustrationAnchor>
    ): List<NovelVnBeat> {
        if (beats.isEmpty() || illustrations.isEmpty()) return beats
        val ordered = normalizeAnchors(illustrations)
        if (ordered.isEmpty()) return beats

        val mapped = ordered.map { anchor ->
            anchor to matchBeatIndex(beats, anchor.charOffset)
        }.sortedBy { it.second }

        var activeReusedPath: String? = null
        var nextIdx = 0
        return beats.mapIndexed { idx, beat ->
            var beatAnchoredPath: String? = null
            while (nextIdx < mapped.size && mapped[nextIdx].second <= idx) {
                activeReusedPath = mapped[nextIdx].first.imagePath
                if (mapped[nextIdx].second == idx) {
                    beatAnchoredPath = mapped[nextIdx].first.imagePath
                }
                nextIdx++
            }
            val filledBg = beat.backgroundPath?.takeIf(String::isNotBlank) ?: activeReusedPath
            val filledCg = beat.cgPath?.takeIf(String::isNotBlank) ?: beatAnchoredPath
            if (filledBg == beat.backgroundPath && filledCg == beat.cgPath) beat
            else beat.copy(backgroundPath = filledBg, cgPath = filledCg)
        }
    }

    /** Generates ordered "By Scene" film-strip acts from reused chapter illustrations. */
    fun buildActs(
        beats: List<NovelVnBeat>,
        illustrations: List<ChapterIllustrationAnchor>
    ): List<VnIllustrationAct> {
        if (beats.isEmpty()) return emptyList()
        val anchors = normalizeAnchors(illustrations)
        if (anchors.isNotEmpty()) {
            val seenPaths = mutableSetOf<String>()
            val out = mutableListOf<VnIllustrationAct>()
            for (anchor in anchors) {
                if (!seenPaths.add(anchor.imagePath)) continue
                val beatIdx = matchBeatIndex(beats, anchor.charOffset)
                val beat = beats[beatIdx]
                val excerpt = anchor.sourceText.trim().ifBlank { beat.text.trim() }
                    .replace('\n', ' ')
                    .take(MAX_EXCERPT_CHARS)
                out += VnIllustrationAct(
                    actIndex = out.size + 1,
                    imagePath = anchor.imagePath,
                    anchorBeatIndex = beatIdx,
                    charOffset = anchor.charOffset ?: beat.charStart,
                    excerpt = excerpt
                )
            }
            return out
        }
        // Fallback: derive acts from dedicated VN backgrounds/CGs already attached to beats.
        val out = mutableListOf<VnIllustrationAct>()
        var lastPath: String? = null
        beats.forEachIndexed { idx, beat ->
            val path = beat.cgPath?.takeIf(String::isNotBlank) ?: beat.backgroundPath?.takeIf(String::isNotBlank)
            if (path != null && path != lastPath) {
                lastPath = path
                out += VnIllustrationAct(
                    actIndex = out.size + 1,
                    imagePath = path,
                    anchorBeatIndex = idx,
                    charOffset = beat.charStart,
                    excerpt = beat.text.trim().replace('\n', ' ').take(MAX_EXCERPT_CHARS)
                )
            }
        }
        return out
    }

    /** Extracts reusable local-file illustration anchors for one chapter (zero paid generation). */
    fun anchorsFromEntities(
        images: List<com.mozhi.reader.core.database.entity.IllustrationEntity>,
        bookId: Long,
        chapterIndex: Int
    ): List<ChapterIllustrationAnchor> = images
        .filter {
            it.bookId == bookId && it.chapterIndex == chapterIndex && it.imagePath.isNotBlank() &&
                java.io.File(it.imagePath).let { f -> f.isFile && f.length() > 0L }
        }
        .map { ChapterIllustrationAnchor(it.id, it.imagePath, it.charOffset, it.sourceText, it.createdAt) }

    private fun normalizeAnchors(illustrations: List<ChapterIllustrationAnchor>): List<ChapterIllustrationAnchor> =
        illustrations
            .filter { it.imagePath.isNotBlank() }
            .sortedWith(compareBy<ChapterIllustrationAnchor>({ it.charOffset ?: Int.MAX_VALUE }, { it.createdAt }, { it.id }))

    private fun matchBeatIndex(beats: List<NovelVnBeat>, charOffset: Int?): Int {
        if (charOffset == null || charOffset <= 0) return 0
        val idx = beats.indexOfFirst { it.charEnd > charOffset }
        return if (idx < 0) beats.lastIndex else idx
    }

    private const val MAX_EXCERPT_CHARS = 58
}
