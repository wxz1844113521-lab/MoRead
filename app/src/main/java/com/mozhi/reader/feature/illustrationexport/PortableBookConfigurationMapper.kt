package com.mozhi.reader.feature.illustrationexport

import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.feature.illustrationexport.portable.PortableBookConfiguration
import com.mozhi.reader.feature.illustrationexport.portable.PortableCharacter
import com.mozhi.reader.feature.illustrationexport.portable.PortableCharacterLook
import com.mozhi.reader.feature.illustrationexport.portable.PortableGenerationPreset
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class PortableLoreEntry(
    val portableId: String,
    val title: String = "",
    val content: String = "",
    val keys: List<String> = emptyList(),
    val secondaryKeys: List<String> = emptyList(),
    val isConstant: Boolean = false,
    val enabled: Boolean = true,
    val order: Int = 100,
    val selectiveLogic: String = "AND_ANY",
    val useRegex: Boolean = false,
    val source: String = "MANUAL"
)

@Serializable
data class PortableDirectorPreset(
    val id: String,
    val name: String,
    val targetModelType: String = "TAG",
    val systemPrompt: String = "",
    val prefill: String = "",
    val temperature: Float? = null,
    val topP: Float? = null,
    val maxTokens: Int? = null,
    val qualityPrefix: String = "",
    val negativePrompt: String = "",
    val version: Int = 1
)

@Serializable
data class PortableBookConfigurationSnapshot(
    val schemaVersion: Int = SCHEMA_VERSION,
    val book: PortableBookConfiguration,
    val characters: List<PortableCharacter> = emptyList(),
    val automation: PortableAutomationPolicy = PortableAutomationPolicy(),
    val loreEntries: List<PortableLoreEntry> = emptyList(),
    val directorPresets: List<PortableDirectorPreset> = emptyList()
) {
    companion object {
        // 3：移除已取消的每日图片上限字段（dailyImageLimit）；可选附带视觉设定与导演预设。
        const val SCHEMA_VERSION = 3
    }
}

@Serializable
data class PortableAutomationPolicy(
    val mode: String = "MANUAL",
    val density: String = "ADAPTIVE",
    val customImageCount: Int = 4,
    val preGenerateChapters: Int = 1
)

object PortableBookConfigurationMapper {
    private val json = Json { encodeDefaults = true; explicitNulls = false }
    private val sensitiveAssignment = Regex(
        "(?i)\\b(api[_ -]?key|access[_ -]?token|refresh[_ -]?token|token|password|passwd|secret|authorization|credential)\\b(\\s*[:=]\\s*)([^\\s,;]+)"
    )
    private val bearerToken = Regex("(?i)\\bBearer\\s+[^\\s,;]+")

    fun encode(
        title: String,
        style: StyleSpec,
        looks: List<LookSpec>,
        policy: IllustrationAutomationPolicy,
        loreEntries: List<LoreEntry> = emptyList(),
        directorPresets: List<DirectorPreset> = emptyList()
    ): String {
        policy.validate()
        val snapshot = PortableBookConfigurationSnapshot(
            book = PortableBookConfiguration(
                title = safeText(title),
                visualStyleTags = (splitTags(style.natural) + splitTags(style.tags)).distinct(),
                negativeStyleTags = splitTags(style.negative),
                palette = emptyList(),
                generationPreset = style.toPortableGenerationPreset()
            ),
            characters = looks.toPortableCharacters(),
            automation = PortableAutomationPolicy(
                mode = policy.mode.name,
                density = policy.density.name,
                customImageCount = policy.customImageCount,
                preGenerateChapters = policy.preGenerateChapters
            ),
            loreEntries = loreEntries
                .sortedWith(compareBy({ it.order }, { it.id }))
                .map(::toPortableLoreEntry),
            directorPresets = directorPresets
                .filterNot(DirectorPreset::builtIn)
                .sortedBy(DirectorPreset::id)
                .map(::toPortableDirectorPreset)
        )
        return json.encodeToString(snapshot)
    }

    private fun toPortableLoreEntry(entry: LoreEntry) = PortableLoreEntry(
        portableId = safeText(entry.id),
        title = safeText(entry.title),
        content = safeText(entry.content),
        keys = entry.keys.map(::safeText).filter(String::isNotBlank),
        secondaryKeys = entry.secondaryKeys.map(::safeText).filter(String::isNotBlank),
        isConstant = entry.isConstant,
        enabled = entry.enabled,
        order = entry.order,
        selectiveLogic = entry.selectiveLogic.name,
        useRegex = entry.useRegex,
        source = entry.source.name
    )

    private fun toPortableDirectorPreset(preset: DirectorPreset) = PortableDirectorPreset(
        id = safeText(preset.id),
        name = safeText(preset.name),
        targetModelType = preset.targetModelType.name,
        systemPrompt = safeText(preset.systemPrompt),
        prefill = safeText(preset.prefill),
        temperature = preset.temperature,
        topP = preset.topP,
        maxTokens = preset.maxTokens,
        qualityPrefix = safeText(preset.qualityPrefix),
        negativePrompt = safeText(preset.negativePrompt),
        version = preset.version
    )

    private fun StyleSpec.toPortableGenerationPreset(): PortableGenerationPreset? {
        val dimensions = size?.lowercase()?.split('x')?.mapNotNull(String::toIntOrNull)
            ?.takeIf { it.size == 2 && it.all { dimension -> dimension in 1..4096 } }
            ?: return null
        val parameters = generation ?: return null
        val steps = parameters.steps ?: return null
        val scale = parameters.scale ?: return null
        val sampler = parameters.sampler?.takeIf(String::isNotBlank) ?: return null
        return PortableGenerationPreset(
            modelFamily = "novelai",
            width = dimensions[0],
            height = dimensions[1],
            steps = steps,
            scale = scale.toDouble(),
            sampler = safeText(sampler),
            noiseSchedule = "native",
            qualityTags = splitTags(tags)
        )
    }

    private fun List<LookSpec>.toPortableCharacters(): List<PortableCharacter> =
        groupBy(LookSpec::characterKey).toSortedMap().entries.mapIndexed { index, (key, characterLooks) ->
            PortableCharacter(
                portableKey = "character-${index + 1}",
                displayName = safeText(key),
                looks = characterLooks.sortedBy(LookSpec::sinceChapter).mapIndexed { lookIndex, look ->
                    val features = buildMap {
                        look.natural.takeIf(String::isNotBlank)?.let { put("appearance", safeText(it)) }
                        look.tags.takeIf(String::isNotBlank)?.let { put("tags", safeText(it)) }
                        look.attributes.forEachIndexed { attributeIndex, attribute ->
                            put("attribute-${attributeIndex + 1}", safeText("${attribute.label}: ${attribute.value}"))
                        }
                    }
                    PortableCharacterLook(
                        portableId = "character-${index + 1}-look-${lookIndex + 1}",
                        label = safeText(look.name),
                        sinceChapter = look.sinceChapter,
                        features = features
                    )
                }
            )
        }

    private fun splitTags(value: String): List<String> = value.split(',')
        .map { safeText(it).trim() }
        .filter(String::isNotEmpty)
        .distinct()

    private fun safeText(value: String): String = sensitiveAssignment
        .replaceSensitive(bearerToken.replaceSensitive(value))
        .take(MAX_TEXT_LENGTH)

    private fun Regex.replaceSensitive(value: String): String = replace(value) { match ->
        when (this) {
            bearerToken -> "Bearer [REDACTED]"
            else -> "${match.groupValues[1]}${match.groupValues[2]}[REDACTED]"
        }
    }

    private const val MAX_TEXT_LENGTH = 24_000
}