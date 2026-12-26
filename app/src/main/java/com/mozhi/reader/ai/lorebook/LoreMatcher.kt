package com.mozhi.reader.ai.lorebook

/**
 * Sliding-window keyword/regex matcher for the Visual Lorebook.
 * A green-light entry is triggered by its primary keys (substring or regex) matched against the
 * selected excerpt plus the preceding context window (so pronouns like “她/少年” still resolve),
 * then filtered by secondary keys + selective logic.
 */
object LoreMatcher {
    const val DEFAULT_WINDOW_CHARS = 400
    const val DEFAULT_MAX_PARAGRAPHS = 3
    const val DEFAULT_MAX_RECURSION_DEPTH = 3
    const val MAX_RECURSION_DEPTH = 5
    const val MAX_KEY_CHARS = 64
    const val MAX_REGEX_CHARS = 200

    /** Returns up to [windowChars] chars / [maxParagraphs] paragraphs before [startOffset], never past [readableEnd]. */
    fun windowBefore(
        body: String,
        startOffset: Int,
        readableEnd: Int = body.length,
        windowChars: Int = DEFAULT_WINDOW_CHARS,
        maxParagraphs: Int = DEFAULT_MAX_PARAGRAPHS
    ): String {
        val limit = minOf(body.length, readableEnd.coerceAtLeast(0))
        val end = startOffset.coerceIn(0, limit)
        if (end <= 0) return ""
        val maxChars = windowChars.coerceAtLeast(0)
        if (maxChars == 0) return ""
        val rawStart = (end - maxChars).coerceAtLeast(0)
        val slice = body.substring(rawStart, end)
        val paragraphs = slice.split(Regex("\\r?\\n+")).map { it.trim() }.filter { it.isNotBlank() }
        if (paragraphs.isEmpty()) return ""
        val startsInsideParagraph = rawStart > 0 &&
            body[rawStart - 1] != '\n' && body[rawStart - 1] != '\r'
        val complete = if (startsInsideParagraph && paragraphs.size > 1) paragraphs.drop(1) else paragraphs
        return complete.takeLast(maxParagraphs.coerceAtLeast(1)).joinToString("\n")
    }

    fun match(
        entries: List<LoreEntry>,
        selection: String,
        window: String = "",
        maxRecursionDepth: Int = DEFAULT_MAX_RECURSION_DEPTH
    ): LoreHits {
        val selectionText = selection.trim()
        val windowText = window.trim()
        val constant = mutableListOf<ActiveLore>()
        val triggered = mutableListOf<ActiveLore>()
        val warnings = mutableListOf<String>()
        val triggeredIds = mutableSetOf<String>()
        val frontier = mutableListOf<String>()
        val candidates = mutableListOf<LoreEntry>()

        for (entry in entries) {
            if (!entry.enabled || entry.content.isBlank()) continue
            if (entry.isConstant) {
                constant += ActiveLore(entry.id, entry.title, entry.order, entry.content, constant = true)
                if (!entry.preventRecursion) frontier += entry.content.trim()
                continue
            }
            if (entry.keys.isEmpty()) continue
            val primary = matchedKeys(entry, entry.keys, selectionText, windowText, warnings)
            if (primary.isNotEmpty() && secondaryPasses(entry, selectionText, windowText, warnings)) {
                triggered += ActiveLore(
                    id = entry.id, title = entry.title, order = entry.order, content = entry.content,
                    constant = false, matchedKeys = primary.map { it.first }.distinct(),
                    matchedInWindow = primary.any { it.second },
                    matchedByRecursion = false
                )
                triggeredIds += entry.id
                if (!entry.preventRecursion) frontier += entry.content.trim()
            } else {
                candidates += entry
            }
        }

        val clampedDepth = maxRecursionDepth.coerceIn(0, MAX_RECURSION_DEPTH)
        if (clampedDepth > 0 && candidates.isNotEmpty()) {
            val accumulatedRecursion = StringBuilder()
            for (depth in 1..clampedDepth) {
                val newlyAdded = frontier.filter(String::isNotBlank)
                if (newlyAdded.isEmpty()) break
                if (accumulatedRecursion.isNotEmpty()) accumulatedRecursion.append('\n')
                accumulatedRecursion.append(newlyAdded.joinToString("\n"))
                frontier.clear()
                val combinedWindow = if (windowText.isEmpty()) {
                    accumulatedRecursion.toString()
                } else {
                    "$windowText\n$accumulatedRecursion"
                }
                for (entry in candidates) {
                    if (entry.id in triggeredIds || entry.excludeRecursion) continue
                    val primary = matchedKeys(entry, entry.keys, selectionText, combinedWindow, warnings)
                    if (primary.isEmpty()) continue
                    if (!secondaryPasses(entry, selectionText, combinedWindow, warnings)) continue
                    triggered += ActiveLore(
                        id = entry.id, title = entry.title, order = entry.order, content = entry.content,
                        constant = false, matchedKeys = primary.map { it.first }.distinct(),
                        matchedInWindow = true,
                        matchedByRecursion = true
                    )
                    triggeredIds += entry.id
                    if (!entry.preventRecursion) frontier += entry.content.trim()
                }
            }
        }

        return LoreHits(
            constant = constant.sortedWith(compareBy({ it.order }, { it.id })),
            triggered = triggered.sortedWith(compareBy({ it.order }, { it.id })),
            warnings = warnings.distinct()
        )
    }

    /** Static validation used by snapshots/previews: reports invalid regex patterns without running a match. */
    fun validate(entries: List<LoreEntry>): List<String> = buildList {
        for (entry in entries) {
            if (!entry.enabled) continue
            for (key in entry.keys + entry.secondaryKeys) {
                val trimmed = key.trim()
                if (trimmed.isEmpty() || trimmed.length > MAX_KEY_CHARS) {
                    add("条目「${entry.title.ifBlank { entry.id }}」的触发词长度超过 $MAX_KEY_CHARS 字符，已跳过该项。")
                    continue
                }
                if (entry.useRegex) {
                    if (trimmed.length > MAX_REGEX_CHARS) {
                        add("条目「${entry.title.ifBlank { entry.id }}」的正则过长（> $MAX_REGEX_CHARS 字符），已跳过该项。")
                    } else {
                        runCatching { Regex(trimmed, RegexOption.IGNORE_CASE) }.onFailure {
                            add("条目「${entry.title.ifBlank { entry.id }}」的正则无效：$trimmed")
                        }
                    }
                }
            }
        }
    }.distinct()

    private fun secondaryPasses(entry: LoreEntry, selection: String, window: String, warnings: MutableList<String>): Boolean {
        if (entry.secondaryKeys.isEmpty()) return true
        val secondaryHits = entry.secondaryKeys.map { key ->
            matchedKeys(entry, listOf(key), selection, window, warnings).isNotEmpty()
        }
        return when (entry.selectiveLogic) {
            SelectiveLogic.AND_ANY -> secondaryHits.any { it }
            SelectiveLogic.AND_ALL -> secondaryHits.all { it }
            SelectiveLogic.NOT_ANY -> secondaryHits.none { it }
            SelectiveLogic.NOT_ALL -> !secondaryHits.all { it }
        }
    }

    /** Returns (key, matchedInWindowOnly) pairs for every key hitting the selection or window. */
    private fun matchedKeys(
        entry: LoreEntry, keys: List<String>, selection: String, window: String, warnings: MutableList<String>
    ): List<Pair<String, Boolean>> {
        val hits = mutableListOf<Pair<String, Boolean>>()
        for (raw in keys) {
            val key = raw.trim()
            if (key.isEmpty() || key.length > MAX_KEY_CHARS) continue
            if (entry.useRegex) {
                if (key.length > MAX_REGEX_CHARS) continue
                val regex = runCatching { Regex(key, RegexOption.IGNORE_CASE) }.getOrElse {
                    warnings += "条目「${entry.title.ifBlank { entry.id }}」的正则无效，已跳过：$key"
                    continue
                }
                val inSelection = selection.isNotEmpty() && regex.containsMatchIn(selection)
                val inWindow = window.isNotEmpty() && regex.containsMatchIn(window)
                if (inSelection) hits += key to false else if (inWindow) hits += key to true
            } else {
                val inSelection = selection.contains(key, ignoreCase = true)
                val inWindow = window.contains(key, ignoreCase = true)
                if (inSelection) hits += key to false else if (inWindow) hits += key to true
            }
        }
        return hits
    }
}
