package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.media.ImagePromptQuality
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Expands ST chatu8 JSON role-call macros such as:
 * `${"name":"...", "angle":..., "upperBody":..., "lowerBody":...}$`
 *
 * Runs before `$角色名$` expansion. Never leaves JSON quotes, curly braces or `$` shells in the prompt.
 */
internal object StJsonRoleCallExpander {
    private val lenientJson = Json {
        isLenient = true
        ignoreUnknownKeys = true
    }
    private val trailingCommaRegex = Regex(""",\s*([}\]])""")
    private val fallbackPairRegex = Regex(
        """["']?(name|angle|upperBody|lowerBody|upper_body|lower_body)["']?\s*[:：]\s*["']([^"']*)["']""",
        RegexOption.IGNORE_CASE
    )

    fun expand(
        text: String,
        characters: Map<String, String>,
        outfits: Map<String, String>,
        warnings: MutableList<String>? = null
    ): String {
        if (!text.contains('$')) return text
        val out = StringBuilder(text.length)
        var cursor = 0
        while (cursor < text.length) {
            val dollarIndex = findNextDollarOpenBrace(text, cursor)
            if (dollarIndex < 0) break
            val braceIndex = nextNonSpaceIndex(text, dollarIndex + 1)
            if (braceIndex >= text.length || text[braceIndex] != '{') break

            out.append(text, cursor, dollarIndex)
            val closeBrace = findMatchingCloseBrace(text, braceIndex)
            if (closeBrace < 0) {
                // Unclosed macro: stop at the next `${` macro opener or line boundary so adjacent macros aren't swallowed.
                val newline = text.indexOf('\n', braceIndex + 1)
                val nextMacro = findNextDollarOpenBrace(text, braceIndex + 1)
                val endIndex = listOf(newline, nextMacro, text.length).filter { it >= 0 }.minOrNull() ?: text.length
                val inner = text.substring(braceIndex + 1, endIndex)
                val chunk = expandMalformedBody("{" + inner + "}", characters, outfits)
                appendChunk(out, chunk)
                warnings?.add("检测到未闭合的 JSON 角色宏，已自动剥除宏外壳并保留可用构图字段")
                cursor = endIndex
                continue
            }

            // Tolerate extra closing braces followed by `$` or missing final `$` while never leaking braces.
            var endIndex = closeBrace + 1
            var scan = endIndex
            while (scan < text.length && text[scan].isWhitespace()) scan++
            while (scan < text.length && text[scan] == '}') {
                scan++
                while (scan < text.length && text[scan].isWhitespace()) scan++
            }
            if (scan < text.length && text[scan] == '$') {
                endIndex = scan + 1
            } else {
                endIndex = closeBrace + 1
            }

            val jsonText = text.substring(braceIndex, closeBrace + 1)
            val chunk = expandObjectBody(jsonText, characters, outfits, warnings)
            appendChunk(out, chunk)
            cursor = endIndex
        }
        if (cursor == 0 && out.isEmpty()) return text
        out.append(text, cursor, text.length)
        return cleanTagBoundaries(out.toString())
    }

    /** Fallback cleanup for [ImageClientSupport.sanitizeEnglishTags]: removes all JSON macro shells. */
    fun stripMacroResidueForSanitize(text: String): String {
        val expanded = expand(text, emptyMap(), emptyMap(), warnings = null)
        return expanded
            .replace(Regex("""\$\{"""), " ")
            .replace(Regex("""\}\$"""), " ")
            .replace(Regex("""["{}$]"""), " ")
            .replace(JSON_KEY_PREFIX_REGEX, " ")
            .replace(Regex("""[ \t]+"""), " ")
    }

    private fun expandObjectBody(
        jsonText: String,
        characters: Map<String, String>,
        outfits: Map<String, String>,
        warnings: MutableList<String>? = null
    ): String {
        val obj = parseObject(jsonText)
        if (obj == null) return expandMalformedBody(jsonText, characters, outfits)
        val normalized = obj.entries.associate { (key, value) -> key.trim().lowercase() to value }
        val parts = ArrayList<String>()

        val name = primitiveString(normalized["name"]).orEmpty().trim()
        if (name.isNotEmpty()) {
            val hit = lookupRole(name, characters, outfits)
            if (hit != null) {
                parts += hit
            } else {
                val safeName = name.replace(Regex("""["{}$<>]"""), "").take(20)
                warnings?.add("JSON 角色宏中的角色「$safeName」未在角色/服装档案中命中，已剥除未命中占位")
            }
        }

        listOf("angle", "upperbody", "lowerbody").forEach { key ->
            val keys = when (key) {
                "upperbody" -> listOf("upperbody", "upper_body")
                "lowerbody" -> listOf("lowerbody", "lower_body")
                else -> listOf("angle")
            }
            val element = keys.firstNotNullOfOrNull { normalized[it] }
            parts += extractTagStrings(element)
        }
        return ImagePromptQuality.mergeUniqueTags(*parts.toTypedArray())
    }

    private fun expandMalformedBody(
        body: String,
        characters: Map<String, String>,
        outfits: Map<String, String>
    ): String {
        val normalized = normalizeChineseJsonPunctuation(body)
        val pairs = fallbackPairRegex.findAll(normalized).associate { match ->
            match.groupValues[1].lowercase() to match.groupValues[2]
        }
        val parts = ArrayList<String>()
        val name = pairs["name"].orEmpty().trim()
        if (name.isNotEmpty()) {
            lookupRole(name, characters, outfits)?.let { parts += it }
        }
        pairs["angle"]?.let { parts += cleanTagString(it) }
        pairs["upperbody"]?.let { parts += cleanTagString(it) }
        pairs["lowerbody"]?.let { parts += cleanTagString(it) }
        return ImagePromptQuality.mergeUniqueTags(*parts.filter(String::isNotBlank).toTypedArray())
    }

    private fun normalizeChineseJsonPunctuation(raw: String): String = raw
        .replace('“', '"').replace('”', '"')
        .replace('‘', '\'').replace('’', '\'')
        .replace('：', ':').replace('，', ',')

    private fun parseObject(jsonText: String): JsonObject? {
        val direct = runCatching { lenientJson.parseToJsonElement(jsonText) as? JsonObject }.getOrNull()
        if (direct != null) return direct
        val normalized = normalizeChineseJsonPunctuation(jsonText)
        val cleaned = trailingCommaRegex.replace(normalized, "$1")
        val cleanedDirect = runCatching { lenientJson.parseToJsonElement(cleaned) as? JsonObject }.getOrNull()
        if (cleanedDirect != null) return cleanedDirect
        val singleQuoted = cleaned.replace(SINGLE_QUOTED_REGEX, "\"$1\"")
        return runCatching { lenientJson.parseToJsonElement(singleQuoted) as? JsonObject }.getOrNull()
    }

    private fun extractTagStrings(element: JsonElement?): List<String> {
        return when (element) {
            is JsonPrimitive -> listOfNotNull(cleanTagString(element.contentOrNull.orEmpty())).filter(String::isNotBlank)
            is JsonArray -> element.flatMap { extractTagStrings(it) }
            is JsonObject -> element.values.flatMap { extractTagStrings(it) }
            else -> emptyList()
        }
    }

    private fun cleanTagString(raw: String): String {
        return raw
            .replace(Regex("""[<>]"""), " ")
            .replace(Regex("""["{}$]"""), " ")
            .replace(JSON_KEY_PREFIX_REGEX, " ")
            .replace(Regex("""[\r\n]+"""), ", ")
            .replace(Regex("""[ \t]+"""), " ")
            .trim(' ', ',', '，', ':', '：')
    }

    private fun lookupRole(name: String, characters: Map<String, String>, outfits: Map<String, String>): String? {
        characters[name]?.let { return it }
        outfits[name]?.let { return it }
        characters.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.let { return it }
        outfits.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.let { return it }
        return null
    }

    private fun primitiveString(element: JsonElement?): String? =
        (element as? JsonPrimitive)?.contentOrNull

    private fun findNextDollarOpenBrace(text: String, fromIndex: Int): Int {
        var index = fromIndex
        while (index < text.length) {
            if (text[index] == '$') {
                val next = nextNonSpaceIndex(text, index + 1)
                if (next < text.length && text[next] == '{') return index
            }
            index++
        }
        return -1
    }

    private fun nextNonSpaceIndex(text: String, fromIndex: Int): Int {
        var i = fromIndex
        while (i < text.length && text[i].isWhitespace()) i++
        return i
    }

    private fun findMatchingCloseBrace(text: String, openIndex: Int): Int {
        var depth = 0
        var quoteChar: Char? = null
        var escaped = false
        var i = openIndex
        while (i < text.length) {
            val ch = text[i]
            if (escaped) {
                escaped = false
            } else if (ch == '\\' && quoteChar != null) {
                escaped = true
            } else if (quoteChar != null) {
                if (ch == quoteChar || (quoteChar == '"' && ch == '”') || (quoteChar == '\'' && ch == '’')) {
                    quoteChar = null
                }
            } else if (ch == '"' || ch == '\'' || ch == '“' || ch == '‘') {
                quoteChar = when (ch) { '“' -> '"'; '‘' -> '\''; else -> ch }
            } else {
                if (ch == '{') depth++
                if (ch == '}') {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        return -1
    }

    private fun appendChunk(out: StringBuilder, chunk: String) {
        if (chunk.isBlank()) return
        if (out.isNotEmpty()) {
            val lastNonSpace = out.lastOrNull { !it.isWhitespace() }
            when (lastNonSpace) {
                null, ',', '(', ':', '，' -> out.append(' ')
                else -> out.append(", ")
            }
        }
        out.append(chunk)
    }

    private fun cleanTagBoundaries(text: String): String {
        var cleaned = text.replace(Regex(""",\s*(?:,\s*)+"""), ", ").replace(Regex("""，\s*，+"""), "，")
        cleaned = cleaned.replace(Regex("""^\s*[,，]+"""), "").replace(Regex("""[,，]+\s*$"""), "")
        return cleaned.trim()
    }

    private val JSON_KEY_PREFIX_REGEX = Regex(
        """(?<![A-Za-z0-9_])["']?(?:name|angle|upperBody|lowerBody|upper_body|lower_body)["']?\s*[:：]""",
        RegexOption.IGNORE_CASE
    )
    private val SINGLE_QUOTED_REGEX = Regex("""'([^'\\]*)'""")
}
