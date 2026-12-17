package com.mozhi.reader.feature.illustrationexport

import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import java.util.Locale

enum class PortableConfigConflictStrategy {
    MERGE_KEEP_EXISTING,
    OVERWRITE_MATCHING
}

enum class PortableConfigCategory {
    STYLE,
    AUTOMATION,
    CHARACTER_LOOK,
    LORE_ENTRY,
    DIRECTOR_PRESET
}

data class PortableLocalConfiguration(
    val style: StyleSpec? = null,
    val looks: List<LookSpec> = emptyList(),
    val automation: IllustrationAutomationPolicy? = null,
    val loreEntries: List<LoreEntry> = emptyList(),
    val directorPresets: List<DirectorPreset> = emptyList()
)

data class PortableConfigurationConflict(
    val category: PortableConfigCategory,
    val identity: String,
    val displayName: String,
    val protectedExisting: Boolean = false
)

data class PortableConfigurationCounts(
    val added: Int = 0,
    val conflicts: Int = 0,
    val overwritten: Int = 0,
    val unchanged: Int = 0
)

data class PortableConfigurationRestorePlan(
    val schemaVersion: Int,
    val strategy: PortableConfigConflictStrategy,
    val styleToApply: StyleSpec?,
    val automationToApply: IllustrationAutomationPolicy?,
    val looksToApply: List<LookSpec>,
    val loreEntriesToApply: List<LoreEntry>,
    val directorPresetsToApply: List<DirectorPreset>,
    val counts: PortableConfigurationCounts,
    val conflicts: List<PortableConfigurationConflict>
) {
    val hasWrites: Boolean
        get() = styleToApply != null || automationToApply != null || looksToApply.isNotEmpty() ||
            loreEntriesToApply.isNotEmpty() || directorPresetsToApply.isNotEmpty()

    val appliedItemCount: Int
        get() = (if (styleToApply != null) 1 else 0) + (if (automationToApply != null) 1 else 0) +
            looksToApply.size + loreEntriesToApply.size + directorPresetsToApply.size
}

data class PortableConfigurationPreviewSummary(
    val schemaVersion: Int,
    val sourceTitle: String,
    val automationMode: String,
    val automationDensity: String,
    val visualStyleTagCount: Int,
    val loreEntryCount: Int,
    val directorPresetCount: Int,
    val characterCount: Int,
    val lookCount: Int,
    val additionCount: Int,
    val conflictCount: Int,
    val overwriteCount: Int,
    val unchangedCount: Int
) {
    val hasChanges: Boolean
        get() = additionCount > 0 || overwriteCount > 0
}

object PortableConfigurationMergePlanner {
    fun plan(
        snapshot: PortableBookConfigurationSnapshot,
        local: PortableLocalConfiguration,
        strategy: PortableConfigConflictStrategy,
        targetBookId: Long
    ): PortableConfigurationRestorePlan {
        PortableBookConfigurationRestorer.validate(snapshot)
        var added = 0
        var conflicts = 0
        var overwritten = 0
        var unchanged = 0
        val conflictDetails = mutableListOf<PortableConfigurationConflict>()

        val materializedStyle = PortableBookConfigurationRestorer.materializeStyle(snapshot.book)
        var styleToApply: StyleSpec? = null
        val existingStyle = local.style
        if (existingStyle == null) {
            added++
            styleToApply = materializedStyle
        } else if (styleContentEquals(existingStyle, materializedStyle)) {
            unchanged++
        } else {
            conflicts++
            conflictDetails += PortableConfigurationConflict(
                category = PortableConfigCategory.STYLE,
                identity = "style",
                displayName = snapshot.book.title
            )
            if (strategy == PortableConfigConflictStrategy.OVERWRITE_MATCHING) {
                overwritten++
                styleToApply = materializedStyle
            }
        }

        val materializedPolicy = PortableBookConfigurationRestorer.materializeAutomation(snapshot.automation)
        var automationToApply: IllustrationAutomationPolicy? = null
        val existingPolicy = local.automation
        if (existingPolicy == null) {
            added++
            automationToApply = materializedPolicy
        } else if (automationContentEquals(existingPolicy, materializedPolicy)) {
            unchanged++
        } else {
            conflicts++
            conflictDetails += PortableConfigurationConflict(
                category = PortableConfigCategory.AUTOMATION,
                identity = "automation",
                displayName = snapshot.automation.mode
            )
            if (strategy == PortableConfigConflictStrategy.OVERWRITE_MATCHING) {
                overwritten++
                automationToApply = materializedPolicy
            }
        }

        val existingLooks = LinkedHashMap<String, LookSpec>()
        local.looks.forEach { look ->
            existingLooks.putIfAbsent(lookKey(look.characterKey, look.sinceChapter), look)
        }
        val looksToApply = mutableListOf<LookSpec>()
        PortableBookConfigurationRestorer.materializeLooks(snapshot).forEach { look ->
            val key = lookKey(look.characterKey, look.sinceChapter)
            val existing = existingLooks[key]
            if (existing == null) {
                added++
                looksToApply += look
            } else if (lookContentEquals(existing, look)) {
                unchanged++
            } else {
                conflicts++
                conflictDetails += PortableConfigurationConflict(
                    category = PortableConfigCategory.CHARACTER_LOOK,
                    identity = key,
                    displayName = "${look.characterKey} / ${look.name}"
                )
                if (strategy == PortableConfigConflictStrategy.OVERWRITE_MATCHING) {
                    overwritten++
                    looksToApply += look.copy(id = existing.id)
                }
            }
        }

        val existingLore = local.loreEntries
        val loreToApply = mutableListOf<LoreEntry>()
        PortableBookConfigurationRestorer.materializeLore(snapshot.loreEntries, targetBookId).forEach { incoming ->
            val matchIndex = existingLore.indexOfFirst { existing ->
                existing.id == incoming.id || (incoming.title.isNotBlank() &&
                    existing.title.trim().equals(incoming.title.trim(), ignoreCase = true))
            }
            if (matchIndex < 0) {
                added++
                loreToApply += incoming
            } else {
                val existing = existingLore[matchIndex]
                if (loreContentEquals(existing, incoming)) {
                    unchanged++
                } else {
                    conflicts++
                    conflictDetails += PortableConfigurationConflict(
                        category = PortableConfigCategory.LORE_ENTRY,
                        identity = incoming.id,
                        displayName = incoming.title.ifBlank { incoming.id }
                    )
                    if (strategy == PortableConfigConflictStrategy.OVERWRITE_MATCHING) {
                        overwritten++
                        loreToApply += incoming.copy(id = existing.id)
                    }
                }
            }
        }

        val builtInPresets = local.directorPresets.filter(DirectorPreset::builtIn)
        val builtInIds = builtInPresets.mapTo(HashSet<String>()) { it.id }
        val builtInNames = builtInPresets.mapTo(HashSet<String>()) { normalizeName(it.name) }
        val customPresets = local.directorPresets.filterNot(DirectorPreset::builtIn)
        val presetsToApply = mutableListOf<DirectorPreset>()
        PortableBookConfigurationRestorer.materializeDirectorPresets(snapshot.directorPresets).forEach { incoming ->
            val protected = incoming.id in builtInIds || normalizeName(incoming.name) in builtInNames
            if (protected) {
                conflicts++
                conflictDetails += PortableConfigurationConflict(
                    category = PortableConfigCategory.DIRECTOR_PRESET,
                    identity = incoming.id,
                    displayName = incoming.name,
                    protectedExisting = true
                )
                return@forEach
            }
            val existing = customPresets.firstOrNull { it.id == incoming.id }
                ?: customPresets.firstOrNull { normalizeName(it.name) == normalizeName(incoming.name) }
            if (existing == null) {
                added++
                presetsToApply += incoming
            } else if (directorContentEquals(existing, incoming)) {
                unchanged++
            } else {
                conflicts++
                conflictDetails += PortableConfigurationConflict(
                    category = PortableConfigCategory.DIRECTOR_PRESET,
                    identity = incoming.id,
                    displayName = incoming.name
                )
                if (strategy == PortableConfigConflictStrategy.OVERWRITE_MATCHING) {
                    overwritten++
                    presetsToApply += incoming.copy(id = existing.id)
                }
            }
        }

        return PortableConfigurationRestorePlan(
            schemaVersion = snapshot.schemaVersion,
            strategy = strategy,
            styleToApply = styleToApply,
            automationToApply = automationToApply,
            looksToApply = looksToApply,
            loreEntriesToApply = loreToApply,
            directorPresetsToApply = presetsToApply,
            counts = PortableConfigurationCounts(
                added = added,
                conflicts = conflicts,
                overwritten = overwritten,
                unchanged = unchanged
            ),
            conflicts = conflictDetails
        )
    }

    fun summarize(
        snapshot: PortableBookConfigurationSnapshot,
        plan: PortableConfigurationRestorePlan
    ): PortableConfigurationPreviewSummary = PortableConfigurationPreviewSummary(
        schemaVersion = snapshot.schemaVersion,
        sourceTitle = snapshot.book.title,
        automationMode = snapshot.automation.mode,
        automationDensity = snapshot.automation.density,
        visualStyleTagCount = snapshot.book.visualStyleTags.size,
        loreEntryCount = snapshot.loreEntries.size,
        directorPresetCount = snapshot.directorPresets.size,
        characterCount = snapshot.characters.size,
        lookCount = snapshot.characters.sumOf { it.looks.size },
        additionCount = plan.counts.added,
        conflictCount = plan.counts.conflicts,
        overwriteCount = plan.counts.overwritten,
        unchangedCount = plan.counts.unchanged
    )

    private fun lookKey(characterKey: String, sinceChapter: Int): String =
        "${characterKey.trim().lowercase(Locale.ROOT)}\u0000$sinceChapter"

    private fun normalizeName(value: String): String = value.trim().lowercase(Locale.ROOT)

    private fun styleContentEquals(first: StyleSpec, second: StyleSpec): Boolean =
        first.natural == second.natural && first.tags == second.tags && first.negative == second.negative &&
            first.size == second.size && first.seed == second.seed &&
            first.generation?.steps == second.generation?.steps &&
            first.generation?.sampler == second.generation?.sampler &&
            first.generation?.scale == second.generation?.scale

    private fun automationContentEquals(
        first: IllustrationAutomationPolicy,
        second: IllustrationAutomationPolicy
    ): Boolean = first.mode == second.mode && first.density == second.density &&
        first.customImageCount == second.customImageCount &&
        first.preGenerateChapters == second.preGenerateChapters

    private fun lookContentEquals(first: LookSpec, second: LookSpec): Boolean =
        first.characterKey.trim().equals(second.characterKey.trim(), ignoreCase = true) &&
            first.name == second.name && first.sinceChapter == second.sinceChapter &&
            first.natural == second.natural && first.tags == second.tags &&
            first.attributes.map { it.label to it.value } == second.attributes.map { it.label to it.value }

    private fun loreContentEquals(first: LoreEntry, second: LoreEntry): Boolean =
        first.title == second.title && first.content == second.content && first.keys == second.keys &&
            first.secondaryKeys == second.secondaryKeys && first.isConstant == second.isConstant &&
            first.enabled == second.enabled && first.order == second.order &&
            first.selectiveLogic == second.selectiveLogic && first.useRegex == second.useRegex &&
            first.source == second.source

    private fun directorContentEquals(first: DirectorPreset, second: DirectorPreset): Boolean =
        first.name == second.name && first.targetModelType == second.targetModelType &&
            first.systemPrompt == second.systemPrompt && first.prefill == second.prefill &&
            first.temperature == second.temperature && first.topP == second.topP &&
            first.maxTokens == second.maxTokens && first.qualityPrefix == second.qualityPrefix &&
            first.negativePrompt == second.negativePrompt && first.version == second.version
}