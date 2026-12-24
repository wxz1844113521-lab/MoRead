package com.mozhi.reader.feature.reader

/** One version belonging to the same illustration shot shown in curtain compare. */
internal data class CompareVersionItem(
    val imageId: String,
    val versionId: String,
    val path: String,
    val versionNumber: Int,
    val isAdoptedCurrent: Boolean
)

/** Pure state model for curtain compare so swap/pick/adopt/delete rules stay unit-testable. */
internal data class CurtainCompareState(
    val versions: List<CompareVersionItem>,
    val leftIndex: Int,
    val rightIndex: Int,
    val splitFraction: Float = 0.5f,
    val draggingDivider: Boolean = false,
    val peekSide: ComparePeekSide? = null
) {
    val left: CompareVersionItem get() = versions[leftIndex.coerceIn(versions.indices)]
    val right: CompareVersionItem get() = versions[rightIndex.coerceIn(versions.indices)]
    val hasThreeOrMore: Boolean get() = versions.size >= 3
    val rightIsAlreadyCurrent: Boolean get() = right.isAdoptedCurrent
}

internal enum class ComparePeekSide { LEFT, RIGHT }

internal object ReaderIllustrationCompareLogic {
    const val MIN_SPLIT = 0.04f
    const val MAX_SPLIT = 0.96f
    const val MAX_ZOOM = 3f

    /** Extracts compare versions for the shot containing [activeSlot]; returns empty if < 2 versions. */
    fun extractVersionsForSlot(
        plan: ReaderIllustrationViewerPlan,
        activeSlot: ReaderIllustrationViewerSlot?,
        adoptedVersionId: String?
    ): List<CompareVersionItem> {
        if (activeSlot == null || activeSlot.versionCount < 2) return emptyList()
        val entries = plan.slots.mapIndexedNotNull { idx, slot ->
            val path = plan.paths.getOrNull(idx)?.takeIf(String::isNotBlank) ?: return@mapIndexedNotNull null
            if (slot.imageId != activeSlot.imageId) null
            else CompareVersionItem(
                imageId = slot.imageId,
                versionId = slot.versionId,
                path = path,
                versionNumber = slot.versionIndex + 1,
                isAdoptedCurrent = if (adoptedVersionId != null) {
                    slot.versionId == adoptedVersionId
                } else {
                    slot.versionId == slot.imageId
                }
            )
        }
        return if (entries.size >= 2) entries else emptyList()
    }

    /** Creates the initial compare state placing the current/previous version left and newest right. */
    fun initialState(versions: List<CompareVersionItem>): CurtainCompareState? {
        if (versions.size < 2) return null
        val adoptedIdx = versions.indexOfFirst { it.isAdoptedCurrent }
        val newestIdx = versions.lastIndex
        val (leftIdx, rightIdx) = when {
            adoptedIdx >= 0 && adoptedIdx != newestIdx -> adoptedIdx to newestIdx
            else -> (newestIdx - 1).coerceAtLeast(0) to newestIdx
        }
        return CurtainCompareState(versions = versions, leftIndex = leftIdx, rightIndex = rightIdx)
    }

    fun clampSplit(value: Float): Float = value.coerceIn(MIN_SPLIT, MAX_SPLIT)

    fun swapSides(state: CurtainCompareState): CurtainCompareState = state.copy(
        leftIndex = state.rightIndex,
        rightIndex = state.leftIndex,
        peekSide = null
    )

    fun selectLeft(state: CurtainCompareState, index: Int): CurtainCompareState {
        if (index !in state.versions.indices) return state
        val nextRight = if (index == state.rightIndex) state.leftIndex else state.rightIndex
        return state.copy(leftIndex = index, rightIndex = nextRight, peekSide = null)
    }

    fun selectRight(state: CurtainCompareState, index: Int): CurtainCompareState {
        if (index !in state.versions.indices) return state
        val nextLeft = if (index == state.leftIndex) state.rightIndex else state.leftIndex
        return state.copy(leftIndex = nextLeft, rightIndex = index, peekSide = null)
    }

    /** Marks [targetVersionId] as the current adopted version inside the compare list. */
    fun markAdopted(state: CurtainCompareState, targetVersionId: String): CurtainCompareState = state.copy(
        versions = state.versions.map { it.copy(isAdoptedCurrent = it.versionId == targetVersionId) }
    )

    /**
     * Removes [deletedVersionId] from the compare list.
     * Returns `null` when fewer than 2 versions remain so the viewer exits compare automatically.
     */
    fun afterDelete(state: CurtainCompareState, deletedVersionId: String): CurtainCompareState? {
        val remaining = state.versions.filterNot { it.versionId == deletedVersionId }
        if (remaining.size < 2) return null
        val renumbered = remaining.mapIndexed { idx, item -> item.copy(versionNumber = idx + 1) }
        val prevLeftId = state.left.versionId
        val prevRightId = state.right.versionId
        val nextLeft = renumbered.indexOfFirst { it.versionId == prevLeftId }.takeIf { it >= 0 } ?: 0
        val nextRight = renumbered.indexOfFirst { it.versionId == prevRightId }
            .takeIf { it >= 0 && it != nextLeft }
            ?: (renumbered.lastIndex.takeIf { it != nextLeft } ?: 0)
        return state.copy(
            versions = renumbered,
            leftIndex = nextLeft,
            rightIndex = nextRight,
            peekSide = null
        )
    }

    /** Returns the fallback version to promote before deleting the currently adopted version. */
    fun replacementBeforeDeletingCurrent(state: CurtainCompareState, target: CompareVersionItem): CompareVersionItem? {
        if (!target.isAdoptedCurrent) return null
        return state.versions.firstOrNull { it.versionId != target.versionId }
    }
}
