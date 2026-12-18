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
    val recommendedAspect: String? = null,
    val builtIn: Boolean = false,
    val updatedAt: Long = 0L,
    /** 可选绑定模型名；为空表示不限制。 */
    val boundModel: String? = null,
    val boundSteps: Int? = null,
    val boundScale: Float? = null,
    val boundSampler: String? = null
)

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
        val schemaVersion: Int = SCHEMA_VERSION,
        val globalStyleId: String? = null,
        val bookStyleOverrides: Map<String, String> = emptyMap(),
        val presets: List<StylePreset> = emptyList()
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
     * Creates or updates a custom preset. Built-in templates are immutable and must be duplicated first.
     * Returns the normalized preset with its server-stamped [StylePreset.updatedAt].
     */
    fun savePreset(preset: StylePreset): StylePreset = AtomicFileStore.withFileLock(file) {
        require(preset.id.isNotBlank()) { "画风预设 ID 不能为空" }
        require(preset.name.isNotBlank()) { "画风预设名称不能为空" }
        val current = read()
        val existing = current.presets.firstOrNull { it.id == preset.id.trim() }
        require(existing?.builtIn != true) { "内置画风模板不可直接改写，请先复制为自定义画风" }
        val stamp = maxOf(System.currentTimeMillis(), (existing?.updatedAt ?: 0L) + 1L)
        val saved = sanitize(preset).copy(builtIn = false, updatedAt = stamp)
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

    /** Deletes a custom preset and clears every reference to it. Built-in templates cannot be deleted. */
    fun deletePreset(id: String): Boolean = AtomicFileStore.withFileLock(file) {
        val current = read()
        val target = current.presets.firstOrNull { it.id == id } ?: return@withFileLock false
        require(!target.builtIn) { "内置画风模板不可删除" }
        val updated = current.copy(
            presets = current.presets.filterNot { it.id == id },
            globalStyleId = current.globalStyleId?.takeIf { it != id },
            bookStyleOverrides = current.bookStyleOverrides.filterValues { it != id }
        )
        write(updated)
        true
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
        return normalize(loaded ?: StylePresetFile())
    }

    private fun write(value: StylePresetFile) {
        val payload = json.encodeToString(StylePresetFile.serializer(), value.copy(schemaVersion = SCHEMA_VERSION))
        AtomicFileStore.writeText(file, payload)
    }

    private fun normalize(raw: StylePresetFile): StylePresetFile {
        val builtIns = BUILT_IN_PRESETS
        val builtInIds = builtIns.mapTo(mutableSetOf()) { it.id }
        val customs = raw.presets
            .map(::sanitize)
            .filter { it.id.isNotEmpty() && it.id !in builtInIds }
            .map { it.copy(builtIn = false) }
            .distinctBy { it.id }
        val all = builtIns + customs
        val ids = all.mapTo(mutableSetOf()) { it.id }
        val global = raw.globalStyleId?.takeIf { it in ids }
        val overrides = raw.bookStyleOverrides.mapNotNull { (rawBookId, styleId) ->
            val bookId = rawBookId.toLongOrNull()?.takeIf { it > 0L } ?: return@mapNotNull null
            styleId.takeIf { it in ids }?.let { bookId.toString() to it }
        }.toMap()
        return StylePresetFile(SCHEMA_VERSION, global, overrides, all)
    }

    private fun sanitize(preset: StylePreset): StylePreset = preset.copy(
        id = preset.id.trim(),
        name = preset.name.trim(),
        artistTags = preset.artistTags.trim(),
        styleTags = preset.styleTags.trim(),
        negativeTags = preset.negativeTags.trim(),
        recommendedAspect = preset.recommendedAspect?.trim()?.takeIf { it.isNotEmpty() },
        boundModel = preset.boundModel?.trim()?.takeIf { it.isNotEmpty() },
        boundSteps = preset.boundSteps?.takeIf { it > 0 }?.coerceAtMost(50),
        boundScale = preset.boundScale?.takeIf { it.isFinite() }?.coerceIn(0f, 10f),
        boundSampler = preset.boundSampler?.trim()?.takeIf { it.isNotEmpty() }
    )

    private fun StylePresetFile.toState(): StylePresetState = StylePresetState(
        presets = presets,
        globalStyleId = globalStyleId,
        bookStyleOverrides = bookStyleOverrides.mapNotNull { (bookId, styleId) ->
            bookId.toLongOrNull()?.takeIf { it > 0L }?.let { it to styleId }
        }.toMap()
    )

    companion object {
        const val SCHEMA_VERSION = 1
        const val LORE_ID_PREFIX = "style-preset-"
        private const val BUILT_IN_STAMP = 1_700_000_000_000L

        fun loreEntryId(styleId: String): String = "$LORE_ID_PREFIX$styleId"

        fun isStyleLoreEntry(entryId: String): Boolean = entryId.startsWith(LORE_ID_PREFIX)

        /** Static alias for the pure [composeStylePrompt] function. */
        fun composeStylePrompt(style: StylePreset): String =
            com.mozhi.reader.core.illustration.vision.composeStylePrompt(style)

        /** Four curated built-in templates; they are always available and always read-only. */
        val BUILT_IN_PRESETS: List<StylePreset> = listOf(
            StylePreset(
                id = "builtin-ink-xianxia",
                name = "修仙水墨国风",
                artistTags = "chinese ink wash painting, shan shui, xieyi, gongbi, traditional chinese painting, xianxia, wuxia",
                styleTags = "flowing robes, misty mountains, rice paper texture, muted ink palette, soft rim light, generous negative space, ethereal atmosphere, elegant brush strokes",
                negativeTags = "modern clothing, neon, photo, 3d render, text, watermark, lowres, blurry, bad anatomy",
                recommendedAspect = "2:3",
                builtIn = true,
                updatedAt = BUILT_IN_STAMP + 1
            ),
            StylePreset(
                id = "builtin-anime-impasto",
                name = "日系动漫厚涂",
                artistTags = "anime style, japanese anime, thick paint, impasto illustration, painterly cel, detailed character art",
                styleTags = "vibrant colors, detailed shading, expressive brush strokes, soft glow, detailed eyes, clean lineart, dramatic lighting, rich texture",
                negativeTags = "realistic, photo, 3d render, text, watermark, lowres, blurry, bad anatomy, extra fingers",
                recommendedAspect = "2:3",
                builtIn = true,
                updatedAt = BUILT_IN_STAMP + 2
            ),
            StylePreset(
                id = "builtin-cinematic-realism",
                name = "电影感写实光影",
                artistTags = "cinematic photography, photorealistic, film still, anamorphic lens, 35mm film, dramatic composition",
                styleTags = "dramatic rim lighting, volumetric light, shallow depth of field, film grain, moody atmosphere, teal and orange palette, high contrast, detailed textures",
                negativeTags = "cartoon, anime, illustration, sketch, text, watermark, lowres, blurry, oversaturated",
                recommendedAspect = "16:9",
                builtIn = true,
                updatedAt = BUILT_IN_STAMP + 3
            ),
            StylePreset(
                id = "builtin-cyber-neon",
                name = "赛博霓虹插画",
                artistTags = "cyberpunk illustration, neon art, synthwave, digital painting, futuristic concept art",
                styleTags = "neon lighting, magenta and cyan glow, glowing reflections, rain-soaked city, holographic signs, night scene, glossy surfaces, high tech atmosphere",
                negativeTags = "daylight, medieval, text, watermark, lowres, blurry, dull colors, bad anatomy",
                recommendedAspect = "1:1",
                builtIn = true,
                updatedAt = BUILT_IN_STAMP + 4
            )
        )
    }
}