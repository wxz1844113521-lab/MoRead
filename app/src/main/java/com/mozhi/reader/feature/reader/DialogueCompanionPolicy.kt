package com.mozhi.reader.feature.reader

import com.mozhi.reader.ai.audiobook.AudiobookSegmentKind
import com.mozhi.reader.ai.audiobook.DraftAudiobookSegment
import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.database.entity.AudiobookSegmentEntity
import com.mozhi.reader.core.datastore.PageMode
import com.mozhi.reader.core.library.AudiobookRoleKind
import com.mozhi.reader.core.speech.DialogueCompanionMode
import com.mozhi.reader.core.speech.DialogueCompanionSettings
import com.mozhi.reader.core.speech.SentenceSegmenter

/**
 * Playable dialogue unit inside a chapter. Narration-interrupted fragments sharing the same
 * audio or [groupKey] are merged into one unit whose [spanRanges] keep every fragment underlined
 * while triggering synthesis/playback only once.
 */
data class CompanionDialogueUnit(
    val id: String,
    val chapterIndex: Int,
    val startOffset: Int,
    val endOffset: Int,
    val text: String,
    val speaker: String? = null,
    val roleId: Long? = null,
    val audioPath: String? = null,
    val groupKey: String? = null,
    val spanRanges: List<IntRange> = listOf(startOffset until endOffset),
    val emotion: String? = null,
    val instruction: String? = null
) {
    fun containsOffset(offset: Int): Boolean =
        spanRanges.any { offset in it }
}

/** Visible dialogue geometry in scroll viewport coordinates (pixels from top of viewport). */
data class CompanionVisibleDialogue(
    val unit: CompanionDialogueUnit,
    val topY: Float,
    val bottomY: Float
)

/** Immutable UI snapshot exposed by the policy and controller. */
data class DialogueCompanionSnapshot(
    val mode: DialogueCompanionMode = DialogueCompanionMode.OFF,
    val pageMode: PageMode = PageMode.PAGINATED,
    val scrollLineFraction: Float = DialogueCompanionSettings.DEFAULT_SCROLL_LINE_FRACTION,
    val activeUnitId: String? = null,
    val playing: Boolean = false,
    val synthesizing: Boolean = false,
    val generation: Long = 0L
) {
    val showDottedUnderlines: Boolean
        get() = mode != DialogueCompanionMode.OFF

    val showReadingLine: Boolean
        get() = mode == DialogueCompanionMode.AUTO_FOLLOW && pageMode == PageMode.SCROLL
}

/** Commands emitted by [DialogueCompanionPolicy] for the controller to execute. */
sealed interface DialogueCompanionAction {
    data object None : DialogueCompanionAction
    data object CancelAll : DialogueCompanionAction
    data class SchedulePageAutoPlay(
        val pageKey: String,
        val queue: List<CompanionDialogueUnit>,
        val debounceMs: Long,
        val generation: Long
    ) : DialogueCompanionAction
    data class PlayQueueNow(
        val queue: List<CompanionDialogueUnit>,
        val generation: Long
    ) : DialogueCompanionAction
    data class PlaySingle(
        val unit: CompanionDialogueUnit,
        val generation: Long
    ) : DialogueCompanionAction
    data class StopCurrent(val unitId: String) : DialogueCompanionAction
}

/**
 * Pure Kotlin state machine governing adaptive dialogue companion across:
 * - [DialogueCompanionMode.OFF]
 * - [DialogueCompanionMode.TAP_DOTTED]
 * - [DialogueCompanionMode.AUTO_FOLLOW] in [PageMode.PAGINATED] vs [PageMode.SCROLL].
 */
class DialogueCompanionPolicy(
    val pageDebounceMs: Long = DEFAULT_PAGE_DEBOUNCE_MS
) {
    private var mode: DialogueCompanionMode = DialogueCompanionMode.OFF
    private var pageMode: PageMode = PageMode.PAGINATED
    private var scrollLineFraction: Float = DialogueCompanionSettings.DEFAULT_SCROLL_LINE_FRACTION
    private var generation: Long = 0L
    private var activeUnitId: String? = null
    private var playing: Boolean = false
    private var synthesizing: Boolean = false
    private var currentPageKey: String? = null
    private var lastCompletedPagedUnitId: String? = null
    private val pendingQueue = ArrayDeque<CompanionDialogueUnit>()
    private val triggeredScrollUnitIds = LinkedHashSet<String>()

    fun snapshot(): DialogueCompanionSnapshot = DialogueCompanionSnapshot(
        mode = mode,
        pageMode = pageMode,
        scrollLineFraction = scrollLineFraction,
        activeUnitId = activeUnitId,
        playing = playing,
        synthesizing = synthesizing,
        generation = generation
    )

    fun onSettingsChanged(
        mode: DialogueCompanionMode,
        pageMode: PageMode,
        scrollLineFraction: Float = this.scrollLineFraction
    ): DialogueCompanionAction {
        val clampedFraction = DialogueCompanionSettings.normalizeScrollLineFraction(scrollLineFraction)
        val modeChanged = this.mode != mode || this.pageMode != pageMode
        this.mode = mode
        this.pageMode = pageMode
        this.scrollLineFraction = clampedFraction
        if (!modeChanged) return DialogueCompanionAction.None
        currentPageKey = null
        lastCompletedPagedUnitId = null
        triggeredScrollUnitIds.clear()
        return cancelActiveAndBump()
    }

    fun onScrollLineMoved(fraction: Float) {
        scrollLineFraction = DialogueCompanionSettings.normalizeScrollLineFraction(fraction)
    }

    /** Called when the user enters a new paged screen (turn, jump, or chapter change). */
    fun onPageEntered(
        pageKey: String,
        unitsOnPage: List<CompanionDialogueUnit>
    ): DialogueCompanionAction {
        if (mode != DialogueCompanionMode.AUTO_FOLLOW || pageMode != PageMode.PAGINATED) {
            return DialogueCompanionAction.None
        }
        val deduped = deduplicateSharedAudioUnits(unitsOnPage)
        val pageChanged = currentPageKey != null && currentPageKey != pageKey
        currentPageKey = pageKey
        val nextGen = bumpAndClearQueue()
        val effectiveQueue = if (pageChanged && lastCompletedPagedUnitId != null &&
            deduped.firstOrNull()?.id == lastCompletedPagedUnitId
        ) {
            deduped.drop(1)
        } else {
            deduped
        }
        lastCompletedPagedUnitId = null
        if (effectiveQueue.isEmpty()) {
            return DialogueCompanionAction.CancelAll
        }
        activeUnitId = null
        synthesizing = false
        playing = false
        effectiveQueue.forEach(pendingQueue::addLast)
        return DialogueCompanionAction.SchedulePageAutoPlay(
            pageKey = pageKey,
            queue = effectiveQueue,
            debounceMs = pageDebounceMs,
            generation = nextGen
        )
    }

    /** Returns true only if the debounced timer still owns the latest page turn generation. */
    fun isGenerationCurrent(targetGeneration: Long): Boolean = targetGeneration == generation

    /**
     * Evaluates visible scroll-mode dialogue units against the horizontal reading line.
     * Units trigger only after entering the reading zone (`topY <= readingLineY`) or when
     * scrolled to the bottom. Scrolling back up never re-triggers already passed units.
     */
    fun onScrollEvaluated(
        visible: List<CompanionVisibleDialogue>,
        readingLineY: Float,
        atBottom: Boolean
    ): DialogueCompanionAction {
        if (mode != DialogueCompanionMode.AUTO_FOLLOW || pageMode != PageMode.SCROLL) {
            return DialogueCompanionAction.None
        }
        val mergedVisible = deduplicateVisibleDialogues(visible)
        val eligible = mergedVisible
            .filter { entry ->
                entry.unit.id !in triggeredScrollUnitIds &&
                    (atBottom || entry.topY <= readingLineY)
            }
            .sortedWith(compareBy({ it.unit.chapterIndex }, { it.unit.startOffset }))
            .map { it.unit }
        if (eligible.isEmpty()) return DialogueCompanionAction.None

        eligible.forEach { markScrollTriggered(it.id) }
        val isBusy = playing || synthesizing || pendingQueue.isNotEmpty()
        if (isBusy) {
            val queuedIds = pendingQueue.mapTo(mutableSetOf()) { it.id }
            eligible.forEach { unit ->
                if (unit.id != activeUnitId && unit.id !in queuedIds) pendingQueue.addLast(unit)
            }
            return DialogueCompanionAction.None
        }
        val nextGen = bumpAndClearQueue()
        eligible.forEach(pendingQueue::addLast)
        return DialogueCompanionAction.PlayQueueNow(queue = eligible, generation = nextGen)
    }

    /**
     * Handles tapping directly on a dialogue unit.
     * Tapping the currently active unit pauses/stops it; tapping another unit immediately
     * switches to it and continues following the active mode.
     */
    fun onUnitTapped(
        tapped: CompanionDialogueUnit,
        contextUnits: List<CompanionDialogueUnit>
    ): DialogueCompanionAction {
        if (mode == DialogueCompanionMode.OFF) return DialogueCompanionAction.None
        val dedupedContext = deduplicateSharedAudioUnits(
            if (contextUnits.any { it.id == tapped.id || it.containsOffset(tapped.startOffset) }) contextUnits
            else contextUnits + tapped
        )
        val canonical = dedupedContext.firstOrNull { candidate ->
            candidate.id == tapped.id ||
                (!tapped.audioPath.isNullOrBlank() && candidate.audioPath == tapped.audioPath) ||
                (!tapped.groupKey.isNullOrBlank() && candidate.groupKey == tapped.groupKey) ||
                candidate.containsOffset(tapped.startOffset)
        } ?: tapped

        if (activeUnitId == canonical.id && (playing || synthesizing)) {
            cancelActiveAndBump()
            return DialogueCompanionAction.StopCurrent(canonical.id)
        }

        val nextGen = bumpAndClearQueue()
        return when (mode) {
            DialogueCompanionMode.OFF -> DialogueCompanionAction.None
            DialogueCompanionMode.TAP_DOTTED -> {
                pendingQueue.addLast(canonical)
                DialogueCompanionAction.PlaySingle(canonical, nextGen)
            }
            DialogueCompanionMode.AUTO_FOLLOW -> {
                val startIndex = dedupedContext.indexOfFirst { it.id == canonical.id }
                if (pageMode == PageMode.PAGINATED) {
                    val tail = if (startIndex >= 0) dedupedContext.subList(startIndex, dedupedContext.size).toList()
                    else listOf(canonical)
                    tail.forEach(pendingQueue::addLast)
                    DialogueCompanionAction.PlayQueueNow(tail, nextGen)
                } else {
                    if (startIndex >= 0) {
                        dedupedContext.subList(0, startIndex + 1).forEach { markScrollTriggered(it.id) }
                    } else {
                        markScrollTriggered(canonical.id)
                    }
                    pendingQueue.addLast(canonical)
                    DialogueCompanionAction.PlayQueueNow(listOf(canonical), nextGen)
                }
            }
        }
    }

    fun onUnitStarted(unitId: String, targetGeneration: Long, isSynthesizing: Boolean) {
        if (targetGeneration != generation) return
        activeUnitId = unitId
        synthesizing = isSynthesizing
        playing = !isSynthesizing
        if (pendingQueue.firstOrNull()?.id == unitId) {
            pendingQueue.removeFirst()
        }
    }

    /** Advances to the next queued item if [targetGeneration] is still active. */
    fun onUnitFinished(unitId: String, targetGeneration: Long): CompanionDialogueUnit? {
        if (targetGeneration != generation) return null
        if (activeUnitId == unitId) {
            if (pageMode == PageMode.PAGINATED && mode == DialogueCompanionMode.AUTO_FOLLOW) {
                lastCompletedPagedUnitId = unitId
            }
            activeUnitId = null
            playing = false
            synthesizing = false
        }
        return pendingQueue.removeFirstOrNull()
    }

    fun onCancelOrExit(): DialogueCompanionAction {
        currentPageKey = null
        lastCompletedPagedUnitId = null
        return cancelActiveAndBump()
    }

    fun resetChapterProgress() {
        currentPageKey = null
        lastCompletedPagedUnitId = null
        triggeredScrollUnitIds.clear()
        cancelActiveAndBump()
    }

    private fun markScrollTriggered(unitId: String) {
        triggeredScrollUnitIds.add(unitId)
        while (triggeredScrollUnitIds.size > MAX_TRACKED_SCROLL_IDS) {
            val it = triggeredScrollUnitIds.iterator()
            if (it.hasNext()) { it.next(); it.remove() } else break
        }
    }

    fun peekPendingQueue(): List<CompanionDialogueUnit> = pendingQueue.toList()

    private fun cancelActiveAndBump(): DialogueCompanionAction {
        bumpAndClearQueue()
        return DialogueCompanionAction.CancelAll
    }

    private fun bumpAndClearQueue(): Long {
        generation += 1L
        pendingQueue.clear()
        activeUnitId = null
        playing = false
        synthesizing = false
        return generation
    }

    companion object {
        const val DEFAULT_PAGE_DEBOUNCE_MS = 320L

        fun shouldShowDottedUnderlines(mode: DialogueCompanionMode): Boolean =
            mode != DialogueCompanionMode.OFF

        fun shouldShowReadingLine(mode: DialogueCompanionMode, pageMode: PageMode): Boolean =
            mode == DialogueCompanionMode.AUTO_FOLLOW && pageMode == PageMode.SCROLL

        /**
         * Merges narration-interrupted fragments sharing the same non-blank [audioPath] or
         * [groupKey] into a single playable unit while preserving every underline span.
         */
        fun deduplicateSharedAudioUnits(
            units: List<CompanionDialogueUnit>
        ): List<CompanionDialogueUnit> {
            if (units.isEmpty()) return units
            val ordered = units.sortedWith(compareBy({ it.chapterIndex }, { it.startOffset }))
            val result = mutableListOf<CompanionDialogueUnit>()
            val indexByDedupKey = mutableMapOf<String, Int>()

            for (unit in ordered) {
                val key = dedupKeyFor(unit)
                val existingIndex = indexByDedupKey[key]
                if (existingIndex == null) {
                    indexByDedupKey[key] = result.size
                    result += unit.copy(id = key)
                } else {
                    val prev = result[existingIndex]
                    val mergedRanges = (prev.spanRanges + unit.spanRanges)
                        .distinct()
                        .sortedBy(IntRange::first)
                    val mergedText = when {
                        prev.text.contains(unit.text) -> prev.text
                        unit.text.contains(prev.text) -> unit.text
                        else -> "${prev.text} ${unit.text}".trim()
                    }
                    result[existingIndex] = prev.copy(
                        startOffset = minOf(prev.startOffset, unit.startOffset),
                        endOffset = maxOf(prev.endOffset, unit.endOffset),
                        text = mergedText,
                        speaker = prev.speaker ?: unit.speaker,
                        roleId = prev.roleId ?: unit.roleId,
                        audioPath = prev.audioPath?.takeIf(String::isNotBlank)
                            ?: unit.audioPath?.takeIf(String::isNotBlank),
                        spanRanges = mergedRanges,
                        emotion = prev.emotion ?: unit.emotion,
                        instruction = prev.instruction ?: unit.instruction
                    )
                }
            }
            return result
        }

        private fun deduplicateVisibleDialogues(
            visible: List<CompanionVisibleDialogue>
        ): List<CompanionVisibleDialogue> {
            if (visible.isEmpty()) return visible
            val grouped = linkedMapOf<String, CompanionVisibleDialogue>()
            for (entry in visible.sortedWith(compareBy({ it.unit.chapterIndex }, { it.unit.startOffset }))) {
                val key = dedupKeyFor(entry.unit)
                val prev = grouped[key]
                if (prev == null) {
                    grouped[key] = entry.copy(unit = entry.unit.copy(id = key))
                } else {
                    val mergedUnit = deduplicateSharedAudioUnits(listOf(prev.unit, entry.unit)).first()
                    grouped[key] = CompanionVisibleDialogue(
                        unit = mergedUnit,
                        topY = minOf(prev.topY, entry.topY),
                        bottomY = maxOf(prev.bottomY, entry.bottomY)
                    )
                }
            }
            return grouped.values.toList()
        }

        private fun dedupKeyFor(unit: CompanionDialogueUnit): String = when {
            !unit.audioPath.isNullOrBlank() -> "audio:${unit.audioPath.trim()}"
            !unit.groupKey.isNullOrBlank() -> "group:${unit.chapterIndex}:${unit.groupKey.trim()}"
            else -> "ch${unit.chapterIndex}:${unit.startOffset}-${unit.endOffset}"
        }

        /**
         * Builds dialogue units preferring existing [AudiobookSegmentEntity] scripts when present,
         * and falling back to lightweight local [DraftAudiobookSegment] rules otherwise.
         */
        fun buildChapterDialogueUnits(
            chapterIndex: Int,
            body: String,
            segments: List<AudiobookSegmentEntity>,
            roles: List<AudiobookRoleEntity>,
            ruleSegments: List<DraftAudiobookSegment>,
            rangeMapper: ((Int, Int) -> IntRange?)? = null
        ): List<CompanionDialogueUnit> {
            if (body.isBlank()) return emptyList()
            val roleById = roles.associateBy(AudiobookRoleEntity::id)
            val ruleDialogues = ruleSegments.filter { it.kind == AudiobookSegmentKind.DIALOGUE }

            val rawUnits = if (segments.isNotEmpty()) {
                segments.mapNotNull { seg ->
                    val mapped = rangeMapper?.invoke(seg.startCharOffset, seg.endCharOffset)
                    val start = (mapped?.first ?: seg.startCharOffset).coerceIn(0, body.length)
                    val end = (mapped?.let { it.last + 1 } ?: seg.endCharOffset).coerceIn(start, body.length)
                    if (end <= start) return@mapNotNull null
                    val role = seg.roleId?.let(roleById::get)
                    val isCharacterRole = role?.kind == AudiobookRoleKind.CHARACTER.name
                    val overlapsRuleDialogue = role == null && ruleDialogues.any { d ->
                        d.startCharOffset < end && d.endCharOffset > start
                    }
                    if (!isCharacterRole && !overlapsRuleDialogue) return@mapNotNull null
                    val speakable = SentenceSegmenter.speakableText(body, start, end)
                    if (speakable.isBlank()) return@mapNotNull null
                    val audio = seg.audioPath?.takeIf(String::isNotBlank)
                    val group = audio ?: "seg:${seg.id}"
                    CompanionDialogueUnit(
                        id = if (audio != null) "audio:$audio" else "ch$chapterIndex:$start-$end",
                        chapterIndex = chapterIndex,
                        startOffset = start,
                        endOffset = end,
                        text = speakable,
                        speaker = role?.name?.takeIf { isCharacterRole && it.isNotBlank() },
                        roleId = role?.id,
                        audioPath = audio,
                        groupKey = group,
                        spanRanges = listOf(start until end),
                        emotion = seg.emotion,
                        instruction = seg.instruction
                    )
                }
            } else {
                ruleDialogues.mapNotNull { seg ->
                    val start = seg.startCharOffset.coerceIn(0, body.length)
                    val end = seg.endCharOffset.coerceIn(start, body.length)
                    if (end <= start) return@mapNotNull null
                    val speakable = SentenceSegmenter.speakableText(body, start, end)
                    if (speakable.isBlank()) return@mapNotNull null
                    val speaker = seg.roleName.takeIf {
                        it.isNotBlank() &&
                            it != DialogueCompanionSettings.UNRESOLVED_DIALOGUE_ROLE &&
                            seg.confidence >= MIN_SPEAKER_CONFIDENCE
                    }
                    CompanionDialogueUnit(
                        id = "ch$chapterIndex:$start-$end",
                        chapterIndex = chapterIndex,
                        startOffset = start,
                        endOffset = end,
                        text = speakable,
                        speaker = speaker,
                        spanRanges = listOf(start until end)
                    )
                }
            }
            return deduplicateSharedAudioUnits(rawUnits)
        }

        private const val MIN_SPEAKER_CONFIDENCE = 0.45f
        private const val MAX_TRACKED_SCROLL_IDS = 200
    }
}
