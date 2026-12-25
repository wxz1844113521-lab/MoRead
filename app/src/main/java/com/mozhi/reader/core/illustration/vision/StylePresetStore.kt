package com.mozhi.reader.core.illustration.vision

import com.mozhi.reader.core.illustrationv2.AtomicFileStore
import java.io.File
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One reusable art-style preset: artist/art-movement tags plus colour, lighting and texture tags. */
@Serializable
data class StylePreset(
    val id: String,
    val name: String,
    val artistTags: String = "",
    val styleTags: String = "",
    val negativeTags: String = "",
    /** Legacy aspect field kept for older JSON files; migrated into [boundSize] on load. */
    val recommendedAspect: String? = null,
    val builtIn: Boolean = false,
    val updatedAt: Long = 0L,
    /** 可选绑定模型名；为空表示不限制。 */
    val boundModel: String? = null,
    val boundSteps: Int? = null,
    val boundScale: Float? = null,
    val boundSampler: String? = null,
    /** 用户备注，例如适合的题材或权重心得。 */
    val note: String = "",
    /** 推荐/绑定像素尺寸，形如 832x1216、1216x832、1024x1024。 */
    val boundSize: String? = null
)

/** Returns the preset's pixel size, preferring [StylePreset.boundSize] and falling back to legacy aspect values. */
fun StylePreset.effectivePixelSize(): String? =
    normalizeStylePixelSize(boundSize) ?: normalizeStylePixelSize(recommendedAspect)

/**
 * Normalizes legacy aspect ratios (2:3, 3:2, 16:9, 1:1) and user-entered WxH / W×H pixel sizes
 * into a lowercase `WxH` string. Returns null for blank or malformed input.
 */
fun normalizeStylePixelSize(raw: String?): String? {
    val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    when (text.replace('：', ':')) {
        "2:3" -> return "832x1216"
        "3:2", "16:9" -> return "1216x832"
        "1:1" -> return "1024x1024"
    }
    val match = Regex("^(\\d{2,5})\\s*[xX×*]\\s*(\\d{2,5})$").matchEntire(text) ?: return null
    val width = match.groupValues[1].toIntOrNull() ?: return null
    val height = match.groupValues[2].toIntOrNull() ?: return null
    if (width !in 64..8192 || height !in 64..8192) return null
    return "${width}x${height}"
}

/**
 * Infers a readable preset name from the first artist tag when the name field is left blank.
 * Strips weight wrappers such as `0.8::...::` and an `artist:` prefix; falls back when no tag exists.
 */
fun inferStylePresetName(artistString: String, fallback: String): String {
    for (rawPart in artistString.split(',', '，', '\n', '\r')) {
        var token = rawPart.trim()
        if (token.isEmpty()) continue
        token = token.replace(Regex("^(?:\\s*::\\s*|\\s*[-+]?\\d+(?:\\.\\d+)?\\s*::\\s*)+"), "")
        token = token.replace("::", "").trim()
        if (token.startsWith("artist:", ignoreCase = true)) {
            token = token.substring("artist:".length).trim()
        }
        if (token.isNotEmpty()) return token
    }
    return fallback.trim()
}

/** Decoded preset store state with book overrides indexed by numeric book id. */
data class StylePresetState(
    val presets: List<StylePreset> = emptyList(),
    val globalStyleId: String? = null,
    val bookStyleOverrides: Map<Long, String> = emptyMap()
) {
    /** Book override wins; otherwise the global default; otherwise no active style. */
    fun activeStyleForBook(bookId: Long): StylePreset? {
        val styleId = bookStyleOverrides[bookId] ?: globalStyleId ?: return null
        return presets.firstOrNull { it.id == styleId }
    }
}

/** Joins artist tags and style tags into one normalized, case-insensitively deduplicated tag prompt. */
fun composeStylePrompt(style: StylePreset): String =
    (splitStyleTags(style.artistTags) + splitStyleTags(style.styleTags))
        .distinctBy { it.lowercase() }
        .joinToString(", ")

/** Normalizes the style-specific negative tags the same way as [composeStylePrompt]. */
fun composeStyleNegative(style: StylePreset): String =
    splitStyleTags(style.negativeTags).distinctBy { it.lowercase() }.joinToString(", ")

private fun splitStyleTags(text: String): List<String> = text
    .split(',', '，', '\n', '\r')
    .map { it.trim().replace(Regex("\\s+"), " ") }
    .filter { it.isNotEmpty() }

/**
 * Persistent store for reusable art style presets with a global default and per-book overrides.
 * Data lives in files/nai-vision/style-presets-v1.json and is written through [AtomicFileStore].
 */
class StylePresetStore(private val file: File) {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true; prettyPrint = true }

    @Serializable
    private data class StylePresetFile(
        val schemaVersion: Int = 1,
        val globalStyleId: String? = null,
        val bookStyleOverrides: Map<String, String> = emptyMap(),
        val presets: List<StylePreset> = emptyList(),
        val seededBuiltIns: Boolean = false
    )

    fun load(): StylePresetState = AtomicFileStore.withFileLock(file) { read().toState() }

    fun presets(): List<StylePreset> = load().presets

    fun globalStyleId(): String? = load().globalStyleId

    fun bookStyleOverrides(): Map<Long, String> = load().bookStyleOverrides

    fun bookStyleId(bookId: Long): String? = load().bookStyleOverrides[bookId]

    /** Resolves the style that applies to [bookId] right now (pure lookup, no mutation). */
    fun activeStyleForBook(bookId: Long): StylePreset? = load().activeStyleForBook(bookId)

    /** Resolves the style that applies to [bookId] for an already loaded state. */
    fun activeStyleForBook(state: StylePresetState, bookId: Long): StylePreset? = state.activeStyleForBook(bookId)

    /** Instance alias for the pure [composeStylePrompt] function. */
    fun composeStylePrompt(style: StylePreset): String =
        com.mozhi.reader.core.illustration.vision.composeStylePrompt(style)

    /**
     * Creates or updates any preset, including the seeded default templates.
     * When [StylePreset.name] is blank, the first artist tag is used as the saved name.
     * Returns the normalized preset with its server-stamped [StylePreset.updatedAt].
     */
    fun savePreset(preset: StylePreset): StylePreset = AtomicFileStore.withFileLock(file) {
        require(preset.id.isNotBlank()) { "画风预设 ID 不能为空" }
        val cleaned = sanitize(preset)
        val combinedArtist = cleaned.artistTags.ifBlank { cleaned.styleTags }
        require(cleaned.name.isNotBlank() || combinedArtist.isNotBlank()) { "画风预设名称不能为空" }
        val current = read()
        val existing = current.presets.firstOrNull { it.id == cleaned.id }
        val stamp = maxOf(System.currentTimeMillis(), (existing?.updatedAt ?: 0L) + 1L)
        val resolvedName = cleaned.name.ifBlank {
            inferStylePresetName(combinedArtist, fallback = "未命名画风")
        }
        val saved = cleaned.copy(
            name = resolvedName,
            builtIn = existing?.builtIn ?: false,
            updatedAt = stamp
        )
        val updated = if (existing == null) current.presets + saved
        else current.presets.map { if (it.id == saved.id) saved else it }
        write(current.copy(presets = updated))
        saved
    }

    /** Copies any preset (built-in included) into a new editable custom preset with a unique name. */
    fun duplicatePreset(id: String, name: String? = null): StylePreset? = AtomicFileStore.withFileLock(file) {
        val current = read()
        val source = current.presets.firstOrNull { it.id == id } ?: return@withFileLock null
        val baseName = name?.trim()?.takeIf { it.isNotEmpty() } ?: "${source.name} (2)"
        var candidate = baseName
        var index = 2
        while (current.presets.any { it.name == candidate }) {
            candidate = "$baseName $index"
            index++
        }
        val stamp = maxOf(System.currentTimeMillis(), source.updatedAt + 1L)
        val copy = sanitize(source).copy(
            id = "custom-${UUID.randomUUID()}",
            name = candidate,
            builtIn = false,
            updatedAt = stamp
        )
        write(current.copy(presets = current.presets + copy))
        copy
    }

    /** Deletes any preset (seeded templates included) and clears every reference to it. */
    fun deletePreset(id: String): Boolean = AtomicFileStore.withFileLock(file) {
        val current = read()
        current.presets.firstOrNull { it.id == id } ?: return@withFileLock false
        val updated = current.copy(
            presets = current.presets.filterNot { it.id == id },
            globalStyleId = current.globalStyleId?.takeIf { it != id },
            bookStyleOverrides = current.bookStyleOverrides.filterValues { it != id }
        )
        write(updated)
        true
    }

    /**
     * Re-adds any missing default template (checked by id) without overwriting presets the user
     * renamed, edited, or created. Returns how many templates were restored.
     */
    fun restoreDefaultPresets(): Int = AtomicFileStore.withFileLock(file) {
        val current = read()
        val existingIds = current.presets.mapTo(mutableSetOf()) { it.id }
        val missing = BUILT_IN_PRESETS.map(::sanitize).filter { it.id !in existingIds }
        if (missing.isEmpty()) return@withFileLock 0
        write(current.copy(presets = current.presets + missing))
        missing.size
    }

    /** Sets or clears (null) the global default style. Returns false when the id does not exist. */
    fun setGlobalStyle(id: String?): Boolean = AtomicFileStore.withFileLock(file) {
        val current = read()
        val next = id?.trim()?.takeIf { it.isNotEmpty() }
        if (next != null && current.presets.none { it.id == next }) return@withFileLock false
        write(current.copy(globalStyleId = next))
        true
    }

    /** Sets or clears (null) one book's style override. Returns false for invalid book id or unknown style. */
    fun setBookStyle(bookId: Long, styleId: String?): Boolean = AtomicFileStore.withFileLock(file) {
        if (bookId <= 0L) return@withFileLock false
        val current = read()
        val next = styleId?.trim()?.takeIf { it.isNotEmpty() }
        if (next != null && current.presets.none { it.id == next }) return@withFileLock false
        val overrides = current.bookStyleOverrides.toMutableMap()
        val key = bookId.toString()
        if (next == null) overrides.remove(key) else overrides[key] = next
        write(current.copy(bookStyleOverrides = overrides))
        true
    }

    fun clearBookStyle(bookId: Long): Boolean = setBookStyle(bookId, null)

    private fun read(): StylePresetFile {
        val loaded = runCatching {
            AtomicFileStore.readWithRecovery(file) { target ->
                json.decodeFromString(StylePresetFile.serializer(), target.readText(Charsets.UTF_8))
            }?.value
        }.getOrNull()
        val normalized = normalize(loaded)
        if (loaded == null || loaded != normalized) {
            runCatching { write(normalized) }
        }
        return normalized
    }

    private fun write(value: StylePresetFile) {
        val payload = json.encodeToString(
            StylePresetFile.serializer(),
            value.copy(schemaVersion = SCHEMA_VERSION, seededBuiltIns = true)
        )
        AtomicFileStore.writeText(file, payload)
    }

    private fun normalize(raw: StylePresetFile?): StylePresetFile {
        val templates = BUILT_IN_PRESETS.map(::sanitize)
        val templateIds = templates.mapTo(mutableSetOf()) { it.id }
        val cleaned = raw?.presets.orEmpty()
            .map(::sanitize)
            .map(::migrateLegacyNovelAiProsePreset)
            .filter { it.id.isNotEmpty() }
            .distinctBy { it.id }
        val presets: List<StylePreset> = when {
            raw == null -> templates
            raw.schemaVersion < SCHEMA_VERSION -> {
                val customs = cleaned.filter { it.id !in templateIds }.map { it.copy(builtIn = false) }
                templates + customs
            }
            !raw.seededBuiltIns -> {
                if (cleaned.isEmpty()) templates
                else templates + cleaned.filter { it.id !in templateIds }.map { it.copy(builtIn = false) }
            }
            else -> cleaned
        }
        val ids = presets.mapTo(mutableSetOf()) { it.id }
        val global = raw?.globalStyleId?.takeIf { it in ids }
        val overrides = raw?.bookStyleOverrides.orEmpty().mapNotNull { (rawBookId, styleId) ->
            val bookId = rawBookId.toLongOrNull()?.takeIf { it > 0L } ?: return@mapNotNull null
            styleId.takeIf { it in ids }?.let { bookId.toString() to it }
        }.toMap()
        return StylePresetFile(SCHEMA_VERSION, global, overrides, presets, seededBuiltIns = true)
    }

    /**
     * Migrates only presets still carrying the legacy 537-char prose default prefix
     * (`Modern high-budget Japanese light-novel…`). Custom user tags, names, clean custom negatives,
     * bound sizes and notes are never overwritten; safe to run repeatedly (idempotent).
     */
    internal fun migrateLegacyNovelAiProsePreset(preset: StylePreset): StylePreset {
        if (!preset.artistTags.trimStart().startsWith(LEGACY_NOVEL_AI_PROSE_PREFIX)) return preset
        val defaults = BUILT_IN_PRESETS.first { it.id == NOVEL_AI_PRESET_ID }
        val nextArtist = defaults.artistTags
        val nextStyle = preset.styleTags.ifBlank { defaults.styleTags }
        val nextNegative = if (preset.negativeTags.isBlank() || hasNoPrefixNegativeTags(preset.negativeTags)) {
            defaults.negativeTags
        } else {
            preset.negativeTags
        }
        val nextName = if (preset.name.isBlank() || preset.name.trim() in LEGACY_NOVEL_AI_DEFAULT_NAMES) {
            defaults.name
        } else {
            preset.name
        }
        val migrated = preset.copy(
            name = nextName,
            artistTags = nextArtist,
            styleTags = nextStyle,
            negativeTags = nextNegative,
            boundModel = preset.boundModel ?: "nai-diffusion-4-5-full",
            boundSteps = preset.boundSteps ?: 28,
            boundScale = preset.boundScale ?: 5.0f,
            boundSampler = preset.boundSampler ?: "k_euler_ancestral"
        )
        return sanitize(migrated)
    }

    private fun hasNoPrefixNegativeTags(text: String): Boolean =
        text.split(',', '，', '\n', '\r').any { it.trim().lowercase().startsWith("no ") }

    private fun sanitize(preset: StylePreset): StylePreset = preset.copy(
        id = preset.id.trim(),
        name = preset.name.trim(),
        artistTags = preset.artistTags.trim(),
        styleTags = preset.styleTags.trim(),
        negativeTags = preset.negativeTags.trim(),
        recommendedAspect = null,
        boundModel = preset.boundModel?.trim()?.takeIf { it.isNotEmpty() },
        boundSteps = preset.boundSteps?.takeIf { it > 0 }?.coerceAtMost(50),
        boundScale = preset.boundScale?.takeIf { it.isFinite() }?.coerceIn(0f, 10f),
        boundSampler = preset.boundSampler?.trim()?.takeIf { it.isNotEmpty() },
        note = preset.note.trim(),
        boundSize = normalizeStylePixelSize(preset.boundSize) ?: normalizeStylePixelSize(preset.recommendedAspect)
    )

    private fun StylePresetFile.toState(): StylePresetState = StylePresetState(
        presets = presets,
        globalStyleId = globalStyleId,
        bookStyleOverrides = bookStyleOverrides.mapNotNull { (bookId, styleId) ->
            bookId.toLongOrNull()?.takeIf { it > 0L }?.let { it to styleId }
        }.toMap()
    )

    companion object {
        const val SCHEMA_VERSION = 2
        const val LORE_ID_PREFIX = "style-preset-"
        private const val BUILT_IN_STAMP = 1_700_000_000_000L
        private const val NOVEL_AI_PRESET_ID = "builtin-anime-impasto"
        private const val LEGACY_NOVEL_AI_PROSE_PREFIX = "Modern high-budget Japanese light-novel"
        private val LEGACY_NOVEL_AI_DEFAULT_NAMES = setOf("日系动漫厚涂", "Anime Impasto", "Novel Ai")

        fun loreEntryId(styleId: String): String = "$LORE_ID_PREFIX$styleId"

        fun isStyleLoreEntry(entryId: String): Boolean = entryId.startsWith(LORE_ID_PREFIX)

        /** Static alias for the pure [composeStylePrompt] function. */
        fun composeStylePrompt(style: StylePreset): String =
            com.mozhi.reader.core.illustration.vision.composeStylePrompt(style)

        /** Four curated default templates; seeded once and freely editable/deletable afterwards. */
        val BUILT_IN_PRESETS: List<StylePreset> = listOf(
            StylePreset(
                id = "builtin-ink-xianxia",
                name = "修仙水墨国风",
                artistTags = "chinese ink wash painting, shan shui, xieyi, gongbi, traditional chinese painting, xianxia, wuxia",
                styleTags = "flowing robes, misty mountains, rice paper texture, muted ink palette, soft rim light, generous negative space, ethereal atmosphere, elegant brush strokes",
                negativeTags = "modern clothing, neon, photo, 3d render, text, watermark, lowres, blurry, bad anatomy",
                boundSize = "832x1216",
                builtIn = true,
                updatedAt = BUILT_IN_STAMP + 1
            ),
            StylePreset(
                id = "builtin-anime-impasto",
                name = "Novel Ai",
                artistTags = "1.2::artist_collaboration::, 1.4::artist:herohero_(higashi_no_dou)::, " +
                    "1.1::artist:ginhaha::, 1.1::artist:atdan::, 0.9::artist:mignon::, " +
                    "0.9::artist:piromizu::, 0.8::artist:xipa::, year_2024, year_2025",
                styleTags = "clean lineart, delicate shading, soft cel shading, anime coloring, cinematic lighting, " +
                    "detailed eyes, masterpiece, best quality, amazing quality, very aesthetic, absurdres",
                negativeTags = "lowres, bad anatomy, bad hands, extra digits, missing fingers, fused fingers, " +
                    "deformed, text, watermark, signature, username, logo, jpeg artifacts, chromatic aberration, " +
                    "blurry, worst quality, bad quality, multiple views, chibi, 3d, photorealistic",
                boundModel = "nai-diffusion-4-5-full",
                boundSteps = 28,
                boundScale = 5.0f,
                boundSampler = "k_euler_ancestral",
                boundSize = "832x1216",
                builtIn = true,
                updatedAt = BUILT_IN_STAMP + 2
            ),
            StylePreset(
                id = "builtin-cinematic-realism",
                name = "电影感写实光影",
                artistTags = "cinematic photography, photorealistic, film still, anamorphic lens, 35mm film, dramatic composition",
                styleTags = "dramatic rim lighting, volumetric light, shallow depth of field, film grain, moody atmosphere, teal and orange palette, high contrast, detailed textures",
                negativeTags = "cartoon, anime, illustration, sketch, text, watermark, lowres, blurry, oversaturated",
                boundSize = "1216x832",
                builtIn = true,
                updatedAt = BUILT_IN_STAMP + 3
            ),
            StylePreset(
                id = "builtin-cyber-neon",
                name = "赛博霓虹插画",
                artistTags = "cyberpunk illustration, neon art, synthwave, digital painting, futuristic concept art",
                styleTags = "neon lighting, magenta and cyan glow, glowing reflections, rain-soaked city, holographic signs, night scene, glossy surfaces, high tech atmosphere",
                negativeTags = "daylight, medieval, text, watermark, lowres, blurry, dull colors, bad anatomy",
                boundSize = "1024x1024",
                builtIn = true,
                updatedAt = BUILT_IN_STAMP + 4
            )
        )
    }
}