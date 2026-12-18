package com.mozhi.reader.ai.illustrationv2

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeoutException

/**
 * Incremental state machine that consumes streaming deltas and fires [onShotClosed] as soon as a complete
 * shot block closes. It strips `<think>` / `<thinking>` / `<reasoning>` blocks in real time and understands
 * both the SillyTavern `<image>...</image>` protocol and the built-in JSON `"images":[{...},{...}]` protocol.
 */
class StreamingMultiShotParser(
    private val onShotClosed: (String) -> Unit
) {
    private enum class Mode { UNKNOWN, XML, JSON }

    private val thinkFilter = ThinkBlockFilter()
    private val buffer = StringBuilder()
    private var mode = Mode.UNKNOWN
    private var cursor = 0
    private var done = false
    private var closedCount = 0
    private var jsonKeyEnd = -1
    private var jsonArrayStarted = false

    val shotCount: Int get() = closedCount

    fun feed(delta: String) {
        if (done || delta.isEmpty()) return
        val cleaned = thinkFilter.accept(delta)
        if (cleaned.isEmpty()) return
        buffer.append(cleaned)
        scan()
    }

    fun finish() {
        if (done) return
        val tail = thinkFilter.finish()
        if (tail.isNotEmpty()) buffer.append(tail)
        scan()
    }

    private fun scan() {
        if (done) return
        if (mode == Mode.UNKNOWN) detectMode()
        when (mode) {
            Mode.UNKNOWN -> Unit
            Mode.XML -> scanXml()
            Mode.JSON -> scanJson()
        }
    }

    private fun detectMode() {
        val xmlMatch = XML_OPEN.find(buffer)
        val jsonMatch = IMAGES_KEY.find(buffer)
        val firstNonWhitespace = buffer.indexOfFirst { !it.isWhitespace() }
        when {
            xmlMatch != null && (jsonMatch == null || xmlMatch.range.first < jsonMatch.range.first) -> {
                mode = Mode.XML
                cursor = xmlMatch.range.first
            }
            jsonMatch != null -> {
                mode = Mode.JSON
                cursor = 0
            }
            firstNonWhitespace >= 0 && buffer[firstNonWhitespace] == '[' -> {
                mode = Mode.JSON
                jsonKeyEnd = 0
                jsonArrayStarted = true
                cursor = firstNonWhitespace + 1
            }
        }
    }

    private fun scanXml() {
        while (!done) {
            val open = XML_OPEN.find(buffer, cursor)
            if (open == null) {
                val lastLt = buffer.lastIndexOf('<')
                cursor = if (lastLt >= cursor) lastLt else buffer.length
                return
            }
            val close = XML_CLOSE.find(buffer, open.range.last + 1)
            if (close == null) {
                cursor = open.range.first
                return
            }
            val block = buffer.substring(open.range.first, close.range.last + 1).trim()
            cursor = close.range.last + 1
            emit(block)
        }
    }

    private fun scanJson() {
        while (!done) {
            if (!jsonArrayStarted) {
                if (jsonKeyEnd < 0) {
                    val key = IMAGES_KEY.find(buffer, cursor)
                    if (key == null) {
                        cursor = maxOf(0, buffer.length - 8)
                        return
                    }
                    jsonKeyEnd = key.range.last + 1
                }
                var probe = jsonKeyEnd
                while (probe < buffer.length && buffer[probe].isWhitespace()) probe++
                if (probe >= buffer.length) return
                if (buffer[probe] != '[') {
                    done = true
                    return
                }
                jsonArrayStarted = true
                cursor = probe + 1
            }
            while (cursor < buffer.length) {
                val c = buffer[cursor]
                when {
                    c.isWhitespace() || c == ',' -> cursor++
                    c == ']' -> {
                        done = true
                        cursor++
                        return
                    }
                    c == '{' -> {
                        val end = findMatchingBrace(buffer, cursor)
                        if (end < 0) return
                        val block = buffer.substring(cursor, end + 1).trim()
                        cursor = end + 1
                        emit(block)
                    }
                    else -> cursor++
                }
            }
            return
        }
    }

    private fun findMatchingBrace(text: CharSequence, start: Int): Int {
        var depth = 0
        var inString = false
        var escaped = false
        var index = start
        while (index < text.length) {
            val c = text[index]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
            } else {
                when (c) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return index
                    }
                }
            }
            index++
        }
        return -1
    }

    private fun emit(block: String) {
        closedCount++
        onShotClosed(block)
    }

    private companion object {
        val XML_OPEN = Regex("""<image\b[^>]*>""", RegexOption.IGNORE_CASE)
        val XML_CLOSE = Regex("""</image\s*>""", RegexOption.IGNORE_CASE)
        val IMAGES_KEY = Regex(""""images"\s*:""")
    }
}

/** Removes `<think>`/`<thinking>`/`<reasoning>` blocks incrementally, even when tags split across deltas. */
private class ThinkBlockFilter {
    private val pending = StringBuilder()
    private var inThink = false
    private var thinkTag = "think"

    fun accept(delta: String): String {
        pending.append(delta)
        val out = StringBuilder()
        drain(out, final = false)
        return out.toString()
    }

    fun finish(): String {
        val out = StringBuilder()
        drain(out, final = true)
        if (!inThink && pending.isNotEmpty()) {
            out.append(pending)
            pending.setLength(0)
        }
        pending.setLength(0)
        inThink = false
        return out.toString()
    }

    private fun drain(out: StringBuilder, final: Boolean) {
        while (pending.isNotEmpty()) {
            if (inThink) {
                val close = Regex("(?i)</${Regex.escape(thinkTag)}\\s*>").find(pending)
                if (close == null) {
                    if (final) {
                        pending.setLength(0)
                        inThink = false
                        return
                    }
                    val keep = minOf(pending.length, 40)
                    if (pending.length > keep) pending.delete(0, pending.length - keep)
                    return
                }
                pending.delete(0, close.range.last + 1)
                inThink = false
                continue
            }
            val tag = THINK_TAG.find(pending)
            if (tag != null) {
                val start = tag.range.first
                val end = tag.range.last + 1
                val closing = tag.groupValues[1]
                val tagName = tag.groupValues[2].lowercase()
                if (start > 0) out.append(pending, 0, start)
                pending.delete(0, end)
                if (closing != "/") {
                    inThink = true
                    thinkTag = tagName
                }
                continue
            }
            if (final) {
                out.append(pending)
                pending.setLength(0)
                return
            }
            val hold = partialTagStart(pending)
            if (hold >= 0) {
                if (hold > 0) {
                    out.append(pending, 0, hold)
                    pending.delete(0, hold)
                }
                return
            }
            out.append(pending)
            pending.setLength(0)
        }
    }

    private fun partialTagStart(text: CharSequence): Int {
        val lt = text.lastIndexOf('<')
        if (lt < 0) return -1
        val tail = text.substring(lt).lowercase()
        if (tail.length > 32) return -1
        val candidates = listOf("<think", "<thinking", "<reasoning", "</think", "</thinking", "</reasoning")
        val isPrefix = candidates.any { candidate ->
            candidate.startsWith(tail) || (tail.startsWith(candidate) && !tail.contains('>'))
        }
        return if (isPrefix) lt else -1
    }

    private companion object {
        val THINK_TAG = Regex("(?i)<(/?)(think|thinking|reasoning)(?:\\s[^>]*)?>")
    }
}

/** Raised by [collectStreamWithIdleTimeout] when no new delta arrives within the idle window. */
class StreamIdleTimeoutException(val idleTimeoutMs: Long) :
    TimeoutException("流式响应超过 ${idleTimeoutMs}ms 无新数据")

/**
 * Collects [flow] while enforcing an idle timeout between deltas (default 60 seconds) so a stalled
 * relay cannot hang the caller forever. The timeout exception can be caught and retried by the caller.
 */
suspend fun <T> collectStreamWithIdleTimeout(
    flow: Flow<T>,
    idleTimeoutMs: Long = 60_000L,
    onDelta: suspend (T) -> Unit
) {
    require(idleTimeoutMs > 0) { "idleTimeoutMs 必须大于 0" }
    coroutineScope {
        val channel = Channel<T>(Channel.UNLIMITED)
        val upstream = launch {
            try {
                flow.collect { channel.send(it) }
                channel.close()
            } catch (error: Throwable) {
                channel.close(error)
            }
        }
        try {
            while (true) {
                val received = withTimeoutOrNull(idleTimeoutMs) { channel.receiveCatching() }
                    ?: throw StreamIdleTimeoutException(idleTimeoutMs)
                if (received.isClosed) {
                    received.exceptionOrNull()?.let { throw it }
                    break
                }
                onDelta(received.getOrThrow())
            }
        } finally {
            upstream.cancel()
        }
    }
}