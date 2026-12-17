package com.mozhi.reader.feature.illustrationv2.host

import com.mozhi.reader.ai.illustrationv2.SelectedPassage

/**
 * In-memory draft selection state. [unmergedDrafts] remembers the original multi-segment
 * selection so the UI can toggle losslessly between one merged shot and the original paragraphs.
 */
data class DraftMergeState(
    val drafts: List<SelectedPassage> = emptyList(),
    val unmergedDrafts: List<SelectedPassage> = emptyList()
) {
    /** Alias matching the reader-side naming for the original incoming segments. */
    val rawIncomingPassages: List<SelectedPassage> get() = unmergedDrafts
}

/** Pure helpers that merge manual reader selections into a single illustration shot by default. */
object DraftPassageMerger {
    fun canMergePassages(passages: List<SelectedPassage>): Boolean = passages.size > 1

    /**
     * Orders passages by [SelectedPassage.startOffset], joins their texts with newlines, spans from the
     * smallest start offset to the largest end offset and keeps the earliest segment's id and anchor.
     */
    fun mergePassagesIntoSingleShot(passages: List<SelectedPassage>): SelectedPassage {
        require(passages.isNotEmpty()) { "Cannot merge an empty passage list." }
        if (passages.size == 1) return passages.first()
        val ordered = passages.sortedBy { it.startOffset }
        val first = ordered.first()
        return first.copy(
            startOffset = ordered.minOf { it.startOffset },
            endOffset = ordered.maxOf { it.endOffset },
            text = ordered.joinToString("\n") { it.text }
        )
    }

    /** Replaces prior drafts with the incoming manual selection; multiple segments collapse into one draft. */
    fun acceptIncoming(current: DraftMergeState, incoming: List<SelectedPassage>): DraftMergeState {
        if (incoming.isEmpty()) return current
        if (!canMergePassages(incoming)) return DraftMergeState(drafts = incoming)
        return DraftMergeState(
            drafts = listOf(mergePassagesIntoSingleShot(incoming)),
            unmergedDrafts = incoming
        )
    }

    /** Merges multiple drafts into one while remembering the segment list for [splitToParagraphs]. */
    fun mergeToSingle(drafts: List<SelectedPassage>, unmergedDrafts: List<SelectedPassage>): DraftMergeState {
        if (!canMergePassages(drafts)) return DraftMergeState(drafts, unmergedDrafts)
        return DraftMergeState(
            drafts = listOf(mergePassagesIntoSingleShot(drafts)),
            unmergedDrafts = drafts
        )
    }

    /** Restores the remembered segments, or falls back to splitting the draft text on newlines. */
    fun splitToParagraphs(drafts: List<SelectedPassage>, unmergedDrafts: List<SelectedPassage>): DraftMergeState {
        if (unmergedDrafts.size > 1) return DraftMergeState(drafts = unmergedDrafts, unmergedDrafts = unmergedDrafts)
        val split = drafts.flatMap(::splitPassageByNewlines)
        return if (split.size > 1) DraftMergeState(drafts = split) else DraftMergeState(drafts, unmergedDrafts)
    }

    /** Passages used for snapshot/session validation: a merged draft expands back to its original segments. */
    fun snapshotPassages(drafts: List<SelectedPassage>, unmergedDrafts: List<SelectedPassage>): List<SelectedPassage> =
        if (drafts.size == 1 && unmergedDrafts.size > 1) unmergedDrafts else drafts

    /** Splits one passage on newlines, deriving unique ids and offsets inside its original span. */
    fun splitPassageByNewlines(passage: SelectedPassage): List<SelectedPassage> {
        val lines = passage.text.split('\n')
        if (lines.size <= 1) return listOf(passage)
        val parts = mutableListOf<SelectedPassage>()
        var cursor = 0
        lines.forEachIndexed { index, line ->
            val lineStart = cursor
            cursor += line.length + 1
            if (line.isBlank()) return@forEachIndexed
            val start = (passage.startOffset + lineStart).coerceIn(passage.startOffset, passage.endOffset)
            val end = (passage.startOffset + lineStart + line.length).coerceIn(start, passage.endOffset)
            parts += passage.copy(
                id = "${passage.id}-part-${index + 1}",
                startOffset = start,
                endOffset = end,
                text = line,
                stableAnchor = ""
            )
        }
        return parts.ifEmpty { listOf(passage) }
    }
}