package com.mozhi.reader.ai.audiobook

/**
 * Structured inline micro-expression event anchored to an exact position inside a dialogue line.
 * Coordinates refer to the unmodified novel text so book text and Room anchors never shift.
 *
 * @property tag Voice cue label without brackets (e.g. "轻笑", "sigh", "短暂停顿").
 * @property before Substring in the original line right before which this cue should be inserted.
 *   Blank means insert at the very start of the line.
 * @property occurrence 1-based occurrence index of [before] inside the original line.
 */
data class InlineVoiceEvent(
    val tag: String,
    val before: String = "",
    val occurrence: Int = 1
) {
    fun normalized(): InlineVoiceEvent? {
        val cleanTag = InlineVoiceEventCodec.cleanTag(tag)
        if (cleanTag.isEmpty()) return null
        val cleanBefore = before.replace("\r", "").replace("\n", "")
        return InlineVoiceEvent(
            tag = cleanTag,
            before = cleanBefore,
            occurrence = occurrence.coerceAtLeast(1)
        )
    }
}

/**
 * Lossless metadata codec that packs [InlineVoiceEvent] entries into the existing `instruction`
 * field as `[events:tag@before#occ;...]` so Room schema stays untouched and legacy caches keep working.
 */
object InlineVoiceEventCodec {
    private const val PREFIX = "[events:"
    private val EVENTS_BLOCK_REGEX = Regex("\\s*\\[events:[^\\]]*]\\s*", RegexOption.IGNORE_CASE)
    private val STYLE_LEADING_REGEX = Regex("^(?:\\s*\\[style:(?:NATURAL|THEATER)])+\\s*", RegexOption.IGNORE_CASE)
    private val TAG_BRACKET_STRIP = Regex("[\\[\\]()<>【】（）《》「」『』;@#\\r\\n]+")
    private val MULTI_SPACE = Regex("\\s{2,}")

    /** Removes all `[events:...]` blocks while keeping any leading `[style:...]` tag and free-form cue. */
    fun stripEventsMetadata(text: String?): String {
        if (text.isNullOrEmpty()) return ""
        return text.replace(EVENTS_BLOCK_REGEX) { match ->
            if (match.range.first == 0 || match.range.last == text.lastIndex) ""
            else if (match.value.first().isWhitespace() || match.value.last().isWhitespace()) " "
            else ""
        }
            .replace(Regex("[ \\t]{2,}"), " ")
            .trim()
    }

    /** True when the string carries a serialized `[events:...]` metadata marker. */
    fun hasEventsMetadata(text: String?): Boolean =
        !text.isNullOrEmpty() && EVENTS_BLOCK_REGEX.containsMatchIn(text)

    /**
     * Serializes [events] into [instruction] as a strippable metadata block.
     * Preserves any leading `[style:...]` prefix and replaces previous `[events:...]` blocks idempotently.
     */
    fun encode(instruction: String?, events: List<InlineVoiceEvent>): String? {
        val withoutEvents = stripEventsMetadata(instruction)
        val stylePrefix = STYLE_LEADING_REGEX.find(withoutEvents)?.value?.trim().orEmpty()
        val cue = withoutEvents.replace(STYLE_LEADING_REGEX, "").trim()
        val cleanEvents = events.mapNotNull(InlineVoiceEvent::normalized).distinct()
        val parts = buildList {
            if (stylePrefix.isNotEmpty()) add(stylePrefix)
            if (cleanEvents.isNotEmpty()) add(formatBlock(cleanEvents))
            if (cue.isNotEmpty()) add(cue)
        }
        return parts.joinToString(" ").trim().takeIf(String::isNotEmpty)
    }

    /** Decodes all valid [InlineVoiceEvent] items from `[events:...]` metadata blocks. */
    fun decode(instruction: String?): List<InlineVoiceEvent> {
        if (instruction.isNullOrEmpty()) return emptyList()
        return EVENTS_BLOCK_REGEX.findAll(instruction)
            .flatMap { match -> parsePayload(extractPayload(match.value)).asSequence() }
            .distinct()
            .toList()
    }

    /** Formats a validated list of events into `[events:tag@before#occ;...]`. */
    fun formatBlock(events: List<InlineVoiceEvent>): String {
        val encoded = events.mapNotNull(InlineVoiceEvent::normalized).distinct().joinToString(";") { event ->
            val tagPart = percentEncode(event.tag)
            val beforePart = percentEncode(event.before)
            "$tagPart@$beforePart#${event.occurrence}"
        }
        return if (encoded.isEmpty()) "" else "$PREFIX$encoded]"
    }

    /**
     * Inserts formatted inline voice events into [text] without modifying the original text or anchors.
     * All positions are resolved against the original [text] first so earlier insertions never shift
     * subsequent `occurrence` lookups. Events whose non-blank `before` anchor cannot be matched are skipped.
     */
    fun applyInlineEvents(
        text: String,
        events: List<InlineVoiceEvent>,
        formatter: (InlineVoiceEvent) -> String?
    ): String = applyInlineEventsTransformed(
        text = text,
        events = events,
        textTransform = { it },
        formatter = formatter
    )

    /**
     * Resolves all event anchors strictly against the unmodified [text], deduplicates identical
     * `(offset, marker)` insertions, and applies [textTransform] only to original text slices so
     * punctuation normalization never shifts or conflates anchors.
     */
    fun applyInlineEventsTransformed(
        text: String,
        events: List<InlineVoiceEvent>,
        textTransform: (String) -> String,
        formatter: (InlineVoiceEvent) -> String?
    ): String {
        if (text.isEmpty() || events.isEmpty()) return textTransform(text)
        val insertions = mutableListOf<IndexedValue<Pair<Int, String>>>()
        events.forEachIndexed { order, rawEvent ->
            val event = rawEvent.normalized() ?: return@forEachIndexed
            val formatted = formatter(event)?.takeIf(String::isNotBlank) ?: return@forEachIndexed
            val offset = resolveInsertionOffset(text, event.before, event.occurrence) ?: return@forEachIndexed
            insertions += IndexedValue(order, offset to formatted)
        }
        if (insertions.isEmpty()) return textTransform(text)
        // Sort by target offset ascending, keeping original declaration order on ties.
        insertions.sortWith(compareBy<IndexedValue<Pair<Int, String>>> { it.value.first }.thenBy { it.index })
        val seenAtOffset = mutableSetOf<Pair<Int, String>>()
        val deduped = insertions.filter { entry -> seenAtOffset.add(entry.value) }
        return buildString(text.length + deduped.sumOf { it.value.second.length }) {
            var cursor = 0
            for (entry in deduped) {
                val (offset, marker) = entry.value
                if (offset > cursor) {
                    append(textTransform(text.substring(cursor, offset)))
                    cursor = offset
                }
                append(marker)
            }
            if (cursor < text.length) append(textTransform(text.substring(cursor)))
        }
    }

    /** Cleans a single event tag name by stripping brackets, delimiters, and newlines. */
    fun cleanTag(raw: String): String =
        raw.replace(TAG_BRACKET_STRIP, " ").replace(MULTI_SPACE, " ").trim()

    private fun extractPayload(block: String): String {
        val trimmed = block.trim()
        val colon = trimmed.indexOf(':')
        val close = trimmed.lastIndexOf(']')
        if (colon < 0 || close <= colon + 1) return ""
        return trimmed.substring(colon + 1, close).trim()
    }

    private fun parsePayload(payload: String): List<InlineVoiceEvent> {
        if (payload.isBlank()) return emptyList()
        return payload.split(';').mapNotNull { entry ->
            val trimmed = entry.trim()
            if (trimmed.isEmpty()) return@mapNotNull null
            val atIndex = trimmed.indexOf('@')
            if (atIndex < 0) {
                return@mapNotNull InlineVoiceEvent(percentDecode(trimmed), "", 1).normalized()
            }
            val rawTag = percentDecode(trimmed.substring(0, atIndex))
            val remainder = trimmed.substring(atIndex + 1)
            val hashIndex = remainder.lastIndexOf('#')
            val rawBefore: String
            val occ: Int
            if (hashIndex >= 0) {
                val parsedOcc = remainder.substring(hashIndex + 1).trim().toIntOrNull()
                if (parsedOcc != null) {
                    rawBefore = percentDecode(remainder.substring(0, hashIndex))
                    occ = parsedOcc.coerceAtLeast(1)
                } else {
                    rawBefore = percentDecode(remainder)
                    occ = 1
                }
            } else {
                rawBefore = percentDecode(remainder)
                occ = 1
            }
            InlineVoiceEvent(rawTag, rawBefore, occ).normalized()
        }
    }

    private fun resolveInsertionOffset(text: String, before: String, occurrence: Int): Int? {
        if (before.isEmpty()) return 0
        var searchFrom = 0
        var foundCount = 0
        while (searchFrom <= text.length - before.length) {
            val idx = text.indexOf(before, startIndex = searchFrom)
            if (idx < 0) return null
            foundCount += 1
            if (foundCount == occurrence) return idx
            searchFrom = idx + before.length.coerceAtLeast(1)
        }
        return null
    }

    private fun percentEncode(raw: String): String = buildString(raw.length) {
        for (ch in raw) {
            when (ch) {
                '%' -> append("%25")
                '@' -> append("%40")
                '#' -> append("%23")
                ';' -> append("%3B")
                '[' -> append("%5B")
                ']' -> append("%5D")
                '\r' -> append("%0D")
                '\n' -> append("%0A")
                else -> append(ch)
            }
        }
    }

    private fun percentDecode(encoded: String): String {
        if ('%' !in encoded) return encoded
        return buildString(encoded.length) {
            var i = 0
            while (i < encoded.length) {
                if (encoded[i] == '%' && i + 2 < encoded.length) {
                    val hex = encoded.substring(i + 1, i + 3)
                    val code = hex.toIntOrNull(16)
                    if (code != null) {
                        append(code.toChar())
                        i += 3
                        continue
                    }
                }
                append(encoded[i])
                i += 1
            }
        }
    }
}
