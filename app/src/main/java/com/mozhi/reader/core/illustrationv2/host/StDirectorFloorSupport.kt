package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.illustrationv2.ChapterFloorSplitter
import com.mozhi.reader.ai.illustrationv2.FrozenLoreHit
import com.mozhi.reader.ai.lorebook.ActiveLore
import com.mozhi.reader.ai.lorebook.LoreMatcher
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.stpreset.StDirectorInput
import com.mozhi.reader.ai.stpreset.StPresetDirector
import com.mozhi.reader.core.illustration.vision.StylePresetStore
import kotlin.math.ceil

internal data class StFloorLoreBundle(
    val constantLoreText: String,
    val triggeredLoreText: String,
    val loreText: String,
    val frozenHits: List<FrozenLoreHit>
)

internal object StDirectorFloorSupport {
    const val TAIL_CONTEXT_CHARS = 800

    /** Computes the fair shot budget for one floor without exceeding [remainingBudget]. */
    fun allocateFloorShotLimit(
        totalLimit: Int?,
        floorCount: Int,
        floorIndex: Int,
        remainingBudget: Int
    ): Int? {
        if (totalLimit == null) return null
        if (remainingBudget <= 0) return 0
        val remainingFloors = (floorCount - floorIndex).coerceAtLeast(1)
        val share = ceil(remainingBudget.toDouble() / remainingFloors.toDouble()).toInt().coerceAtLeast(1)
        return minOf(remainingBudget, share)
    }

    fun matchLore(loreSnapshot: LoreSnapshot, sliceText: String): StFloorLoreBundle {
        val rawHits = LoreMatcher.match(loreSnapshot.entries, sliceText, "")
        val constantHits = rawHits.constant.filterNot { StylePresetStore.isStyleLoreEntry(it.id) }
        val triggeredHits = rawHits.triggered.filterNot { StylePresetStore.isStyleLoreEntry(it.id) }
        val constantLoreText = formatLore(constantHits, "常驻设定")
        val triggeredLoreText = formatLore(triggeredHits, "本段命中")
        val loreText = listOf(constantLoreText, triggeredLoreText).filter(String::isNotBlank).joinToString("\n\n")
        val frozenHits = (constantHits + triggeredHits).map {
            FrozenLoreHit(it.id, it.title, it.constant, it.matchedKeys, it.content.take(200))
        }
        return StFloorLoreBundle(constantLoreText, triggeredLoreText, loreText, frozenHits)
    }

    fun mergeFrozenLoreHits(existing: List<FrozenLoreHit>, incoming: List<FrozenLoreHit>): List<FrozenLoreHit> {
        if (incoming.isEmpty()) return existing
        val map = LinkedHashMap<String, FrozenLoreHit>()
        existing.forEach { map[it.id] = it }
        incoming.forEach { map.putIfAbsent(it.id, it) }
        return map.values.toList()
    }

    fun splitFloors(body: String, readableEnd: Int, maxFloorChars: Int) = ChapterFloorSplitter.split(
        body = body,
        maxFloorChars = maxFloorChars.coerceAtLeast(1),
        readableEnd = readableEnd
    )

    fun buildFloorInput(
        sliceText: String,
        contextTail: String,
        enabledCharacters: List<String>,
        genericCharacters: List<String>,
        genericOutfits: List<String>,
        loreBundle: StFloorLoreBundle,
        instruction: String,
        floorShotLimit: Int?,
        prevLedger: String,
        prevPrevLedger: String
    ): StDirectorInput = StDirectorInput(
        body = sliceText,
        readableEnd = sliceText.length,
        context = contextTail,
        characters = enabledCharacters,
        genericCharacters = genericCharacters,
        genericOutfits = genericOutfits,
        loreText = loreBundle.loreText,
        userRequest = StPresetDirector.withShotLimit(instruction, floorShotLimit),
        constantLoreText = loreBundle.constantLoreText,
        triggeredLoreText = loreBundle.triggeredLoreText,
        prevLedger = prevLedger,
        prevPrevLedger = prevPrevLedger
    )

    fun nextTailContext(floorText: String, limit: Int = TAIL_CONTEXT_CHARS): String {
        val trimmed = floorText.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.length <= limit) return trimmed
        return StDirectorHostSupport.tailAtParagraphBoundary(trimmed.takeLast(limit))
    }

    private fun formatLore(entries: List<ActiveLore>, label: String): String =
        entries.joinToString("\n\n") { entry ->
            "【$label】" + (if (entry.title.isNotBlank()) "${entry.title}: " else "") + entry.content.trim()
        }
}
