package com.mozhi.reader.ai.media

import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings

/** Visual frame format for a single generated image. Defaults strictly to [SINGLE]. */
enum class ComicPanelMode(val panelCount: Int, val storageKey: String) {
    SINGLE(1, "single"),
    TWO_PANEL(2, "two_panel"),
    THREE_PANEL(3, "three_panel"),
    FOUR_PANEL(4, "four_panel");

    val isMultiPanel: Boolean get() = panelCount >= 2

    companion object {
        fun fromPanelCount(count: Int): ComicPanelMode =
            entries.firstOrNull { it.panelCount == count } ?: SINGLE

        fun fromStorageKey(key: String?): ComicPanelMode =
            entries.firstOrNull { it.storageKey == key } ?: SINGLE
    }
}

/** Auto-illustration multi-panel comic strategy persisted in DataStore (no Room schema change). */
enum class AutoComicStrategy(val value: Int, val storageKey: String) {
    OFF(0, "off"),
    KEY_MOMENTS(1, "key_moments"),
    ACTIVE(2, "active");

    companion object {
        fun fromValue(value: Int): AutoComicStrategy =
            entries.firstOrNull { it.value == value } ?: OFF

        fun fromStorageKey(key: String?): AutoComicStrategy =
            entries.firstOrNull { it.storageKey == key } ?: OFF
    }
}

/**
 * Pure Kotlin rules for NovelAI V5 native single-image multi-panel comic layouts,
 * automatic comic strategy heuristics, Chinese panel draft editing, and embedded aspect caps.
 */
object ComicPanelPromptSupport {
    private val DIALOGUE_PATTERN = Regex("[“”\"「」『』]")
    private val CONFLICT_KEYWORDS = listOf(
        "冲突", "质问", "冷笑", "怒", "反击", "对峙", "挥剑", "推开", "骤然", "震惊",
        "打断", "喝道", "低吼", "争执", "逼近", "转折", "忽然", "突然", "顿住", "僵住",
        "眼神一冷", "拔刀", "抢先", "揭穿", "沉默", "心跳", "颤抖", "泪"
    )
    private val PANEL_HEADER_REGEX = Regex("(?m)^(?:第\\s*([1-4])\\s*格|[Pp]anel\\s*([1-4]))\\s*[：:]\\s*")
    private val PANEL_TAG_GUARD = listOf("comic", "multi-panel", "2koma", "3koma", "4koma")

    /** Returns true when the channel is NovelAI V5 (native Chinese + multi-panel comic strength). */
    fun isNovelAiV5(settings: ImageApiSettings?): Boolean =
        settings != null &&
            settings.provider == ImageApiProvider.NOVELAI &&
            settings.model.trim().startsWith("nai-diffusion-5", ignoreCase = true)

    /** Resolves an optional multi-panel layout for auto-illustration. Always [ComicPanelMode.SINGLE] when OFF. */
    fun resolveAutoComicMode(
        strategy: AutoComicStrategy,
        excerpt: String,
        isNsfw: Boolean = false
    ): ComicPanelMode {
        if (strategy == AutoComicStrategy.OFF) return ComicPanelMode.SINGLE
        val clean = excerpt.trim()
        if (clean.length < 40) return ComicPanelMode.SINGLE
        val dialogueHits = DIALOGUE_PATTERN.findAll(clean).count()
        val conflictHits = CONFLICT_KEYWORDS.count { clean.contains(it) }
        val paragraphBeats = clean.split('\n').count { it.trim().isNotEmpty() }
        return when (strategy) {
            AutoComicStrategy.OFF -> ComicPanelMode.SINGLE
            AutoComicStrategy.KEY_MOMENTS -> {
                val hasDrama = conflictHits >= 2 || (dialogueHits >= 4 && conflictHits >= 1)
                if (!hasDrama || isNsfw && clean.length < 100) ComicPanelMode.SINGLE
                else when {
                    dialogueHits >= 6 && paragraphBeats >= 3 && clean.length >= 180 -> ComicPanelMode.THREE_PANEL
                    else -> ComicPanelMode.TWO_PANEL
                }
            }
            AutoComicStrategy.ACTIVE -> {
                when {
                    (dialogueHits >= 6 || conflictHits >= 3) && clean.length >= 220 -> ComicPanelMode.FOUR_PANEL
                    (dialogueHits >= 4 || conflictHits >= 2) && clean.length >= 120 -> ComicPanelMode.THREE_PANEL
                    dialogueHits >= 2 || conflictHits >= 1 || paragraphBeats >= 2 -> ComicPanelMode.TWO_PANEL
                    else -> ComicPanelMode.SINGLE
                }
            }
        }
    }

    /** Layout descriptor tags/phrases for NovelAI V5 (and compatible natural-language models). */
    fun layoutTagsFor(mode: ComicPanelMode): List<String> = when (mode) {
        ComicPanelMode.SINGLE -> emptyList()
        ComicPanelMode.TWO_PANEL -> listOf("2koma", "2-panel comic", "vertical comic layout", "clean black panel borders", "consistent character design")
        ComicPanelMode.THREE_PANEL -> listOf("3koma", "3-panel comic", "vertical comic strip", "clean black panel borders", "consistent character design")
        ComicPanelMode.FOUR_PANEL -> listOf("4koma", "4-panel comic", "2x2 comic grid", "clean black panel borders", "consistent character design")
    }

    /** Natural-language layout clause for GPT / Gemini / Grok / NovelAI V5 natural prompts. */
    fun layoutSentenceFor(mode: ComicPanelMode): String = when (mode) {
        ComicPanelMode.SINGLE -> ""
        ComicPanelMode.TWO_PANEL -> "A cohesive 2-panel vertical manga comic page with crisp white gutters and black panel borders, maintaining consistent character appearance across both panels."
        ComicPanelMode.THREE_PANEL -> "A cohesive 3-panel vertical manga comic strip with crisp gutters and black panel borders, pacing setup, turn, and reaction with consistent character appearance across all three panels."
        ComicPanelMode.FOUR_PANEL -> "A cohesive 4-panel manga comic layout arranged in a clean 2x2 grid with crisp gutters and black panel borders, pacing four clear sequential beats with consistent character appearance across every panel."
    }

    /** Planner instruction appended only when [mode] is multi-panel. Keeps Batch 1 permanent/outfit split intact. */
    fun buildComicInstructionBlock(
        mode: ComicPanelMode,
        panelDescriptions: List<String> = emptyList(),
        useTags: Boolean = true,
        preservePermanentTraitsOnly: Boolean = false
    ): String {
        if (!mode.isMultiPanel) return ""
        val cleanPanels = normalizePanelList(panelDescriptions, mode.panelCount)
        val hasCustomPanels = cleanPanels.any { it.isNotBlank() }
        val outfitRule = if (preservePermanentTraitsOnly) {
            "Intimate/cleared-outfit scene: preserve permanent facial features, hair, eyes and body marks only; do NOT re-introduce everyday clothing."
        } else {
            "Keep character hair, eyes, facial traits and current outfit strictly consistent across every panel."
        }
        val layoutHint = if (useTags) {
            layoutTagsFor(mode).joinToString(", ")
        } else {
            layoutSentenceFor(mode)
        }
        return buildString {
            append("[MULTI-PANEL COMIC FORMAT: ${mode.panelCount} panels in ONE image]\n")
            append("Layout: $layoutHint\n")
            append("Composition rhythm: vary shot distance (wide/medium/close-up) across panels for clear storytelling without duplicate poses.\n")
            append("Character continuity: $outfitRule\n")
            if (hasCustomPanels) {
                append("Panel-by-panel direction:\n")
                cleanPanels.forEachIndexed { idx, desc ->
                    if (desc.isNotBlank()) append("Panel ${idx + 1}: $desc\n")
                }
            } else {
                append("Break the excerpt into ${mode.panelCount} sequential visual beats labeled Panel 1..Panel ${mode.panelCount}.")
            }
            append("\nDo NOT draw text bubbles with garbled gibberish; focus on expressive visual storytelling.")
        }.trim()
    }

    /**
     * Injects native multi-panel structure into an assembled positive prompt without stripping
     * existing character traits or NSFW tokens. Safe & idempotent when called twice.
     */
    fun injectComicPromptStructure(
        basePrompt: String,
        mode: ComicPanelMode,
        panelDescriptions: List<String> = emptyList(),
        useTags: Boolean = true,
        novelAiV5: Boolean = true
    ): String {
        val base = basePrompt.trim()
        if (!mode.isMultiPanel) return base
        val alreadyTagged = PANEL_TAG_GUARD.any { marker ->
            base.contains(marker, ignoreCase = true)
        }
        val panelBlock = buildFormattedPanelLines(mode, panelDescriptions)
        val layoutPrefix = if (useTags) {
            val tags = layoutTagsFor(mode)
            if (alreadyTagged) "" else tags.joinToString(", ")
        } else {
            if (alreadyTagged) "" else layoutSentenceFor(mode)
        }
        return if (useTags) {
            val parts = buildList {
                if (layoutPrefix.isNotBlank()) add(layoutPrefix)
                if (base.isNotBlank()) add(base)
                if (panelBlock.isNotBlank() && !base.contains("Panel 1:", ignoreCase = true)) {
                    if (novelAiV5) add(panelBlock) else add(panelBlock.replace('\n', ' '))
                }
            }
            if (panelBlock.isNotBlank() && novelAiV5) {
                val head = listOf(layoutPrefix, base).filter(String::isNotBlank).joinToString(", ")
                if (base.contains("Panel 1:", ignoreCase = true)) head
                else listOf(head, panelBlock).filter(String::isNotBlank).joinToString("\n")
            } else {
                ImagePromptQuality.mergeUniqueTags(*parts.toTypedArray())
            }
        } else {
            buildList {
                if (layoutPrefix.isNotBlank()) add(layoutPrefix)
                if (base.isNotBlank()) add(base)
                if (panelBlock.isNotBlank() && !base.contains("Panel 1:", ignoreCase = true)) add(panelBlock)
            }.joinToString("\n").trim()
        }
    }

    /** Recommends a NovelAI-aligned (multiples of 64) canvas size suited for the chosen panel mode. */
    fun preferredCanvasSize(mode: ComicPanelMode, fallbackSize: String?): String? {
        if (!mode.isMultiPanel) return fallbackSize
        return when (mode) {
            ComicPanelMode.SINGLE -> fallbackSize
            ComicPanelMode.TWO_PANEL -> "832x1216"
            ComicPanelMode.THREE_PANEL -> "832x1216"
            ComicPanelMode.FOUR_PANEL -> "1024x1024"
        }
    }

    /** Adaptive reader embedded max height fraction for comic pages so they stay balanced on phones. */
    fun embeddedHeightFractionFor(comicPanelCount: Int, aspect: Float): Float? {
        if (comicPanelCount < 2) return null
        return when {
            comicPanelCount == 4 && aspect >= 0.85f -> 0.62f
            comicPanelCount >= 3 -> 0.68f
            else -> 0.64f
        }
    }

    /** Pads or truncates panel descriptions to exact [panelCount]. */
    fun normalizePanelList(panels: List<String>, panelCount: Int): List<String> {
        val target = panelCount.coerceIn(1, 4)
        return List(target) { idx -> panels.getOrNull(idx)?.trim().orEmpty() }
    }

    /** Formats panel descriptions into readable multi-line Chinese/English overview text. */
    fun composeComicDraftText(mode: ComicPanelMode, panels: List<String>): String {
        if (!mode.isMultiPanel) return panels.firstOrNull().orEmpty().trim()
        val normalized = normalizePanelList(panels, mode.panelCount)
        return normalized.mapIndexed { idx, text ->
            "第${idx + 1}格：${text.trim()}"
        }.joinToString("\n\n")
    }

    /** Splits an overview block back into individual panel descriptions. */
    fun splitComicDraftPanels(text: String, panelCount: Int): List<String> {
        val target = panelCount.coerceIn(1, 4)
        val clean = text.trim()
        if (target == 1) return listOf(clean)
        val matches = PANEL_HEADER_REGEX.findAll(clean).toList()
        if (matches.isNotEmpty()) {
            val result = MutableList(target) { "" }
            matches.forEachIndexed { idx, match ->
                val num = (match.groupValues[1].ifBlank { match.groupValues[2] }).toIntOrNull() ?: return@forEachIndexed
                val slot = (num - 1).coerceIn(0, target - 1)
                val end = matches.getOrNull(idx + 1)?.range?.first ?: clean.length
                result[slot] = clean.substring(match.range.last + 1, end).trim()
            }
            return result
        }
        val paragraphs = clean.split(Regex("\\n\\s*\\n")).map(String::trim).filter(String::isNotEmpty)
        return List(target) { idx -> paragraphs.getOrNull(idx).orEmpty() }
    }

    private fun buildFormattedPanelLines(mode: ComicPanelMode, panels: List<String>): String {
        val normalized = normalizePanelList(panels, mode.panelCount)
        val populated = normalized.mapIndexedNotNull { idx, value ->
            value.takeIf(String::isNotBlank)?.let { "Panel ${idx + 1}: $it" }
        }
        return populated.joinToString("\n")
    }
}
