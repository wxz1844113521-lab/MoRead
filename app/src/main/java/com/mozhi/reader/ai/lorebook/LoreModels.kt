package com.mozhi.reader.ai.lorebook

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
enum class LoreScope { GLOBAL, BOOK }

/** Mirrors SillyTavern selectiveLogic (0..3) so imported worldbooks keep their secondary-key semantics. */
@Serializable
enum class SelectiveLogic { AND_ANY, AND_ALL, NOT_ANY, NOT_ALL }

@Serializable
enum class LoreSource { MANUAL, ST_IMPORT, AI_EXTRACT }

/**
 * A named worldbook group (like SillyTavern's World Info book).
 * Disabling a worldbook suppresses all its entries in snapshots without overwriting each entry's own toggle.
 */
@Serializable
data class LoreWorldbook(
    val id: String,
    val name: String,
    val scope: LoreScope = LoreScope.GLOBAL,
    val bookId: Long? = null,
    val enabled: Boolean = true,
    val description: String = "",
    val source: LoreSource = LoreSource.MANUAL,
    val createdAt: Long = 0,
    val updatedAt: Long = 0
)

/**
 * One entry of the Visual Lorebook (replaces the removed stage-mapped worldbook feature).
 * Constants ("蓝灯", [isConstant]) are always injected; green-light entries ("绿灯") are injected when
 * one of [keys] matches the selection or its sliding context window (or recursively via activated entries)
 * and [secondaryKeys] pass [selectiveLogic].
 */
@Serializable
data class LoreEntry(
    val id: String,
    val title: String = "",
    val scope: LoreScope = LoreScope.BOOK,
    val bookId: Long? = null,
    val isConstant: Boolean = false,
    val enabled: Boolean = true,
    val keys: List<String> = emptyList(),
    val secondaryKeys: List<String> = emptyList(),
    val selectiveLogic: SelectiveLogic = SelectiveLogic.AND_ANY,
    val useRegex: Boolean = false,
    val order: Int = 100,
    val content: String,
    val source: LoreSource = LoreSource.MANUAL,
    val macroWarnings: List<String> = emptyList(),
    val sourceMetadata: Map<String, JsonElement> = emptyMap(),
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val worldbookId: String? = null,
    val preventRecursion: Boolean = false,
    val excludeRecursion: Boolean = false
)

fun LoreEntry.isEffectivelyEnabled(worldbooksById: Map<String, LoreWorldbook>): Boolean =
    enabled && (worldbookId == null || worldbooksById[worldbookId]?.enabled != false)

@Serializable
data class LoreLibrary(
    val schemaVersion: Int = 1,
    val entries: List<LoreEntry> = emptyList(),
    val version: Long = 0,
    val warning: String? = null,
    val worldbooks: List<LoreWorldbook> = emptyList()
)

/** A lorebook entry that will be injected into the director prompt for one shot. */
@Serializable
data class ActiveLore(
    val id: String,
    val title: String,
    val order: Int,
    val content: String,
    val constant: Boolean,
    val matchedKeys: List<String> = emptyList(),
    val matchedInWindow: Boolean = false,
    val matchedByRecursion: Boolean = false
)

/** Frozen lorebook context for one generation session (global + book-scoped enabled entries). */
@Serializable
data class LoreSnapshot(
    val bookId: Long = 0,
    val libraryVersion: Long = 0,
    val fingerprint: String = "no-lore",
    val entries: List<LoreEntry> = emptyList(),
    val warnings: List<String> = emptyList()
) {
    companion object {
        val EMPTY = LoreSnapshot()
    }
}

data class LoreHits(
    val constant: List<ActiveLore> = emptyList(),
    val triggered: List<ActiveLore> = emptyList(),
    val warnings: List<String> = emptyList()
)
