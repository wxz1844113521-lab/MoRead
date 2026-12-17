package com.mozhi.reader.feature.illustrationexport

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
data class PortableBookConfigurationSnapshot(
    val schemaVersion: Int = SCHEMA_VERSION,
    val book: PortableBookConfiguration,
    val characters: List<PortableCharacter> = emptyList(),
    val automation: PortableAutomationPolicy
) {
    companion object {
        const val SCHEMA_VERSION = 2
    }
}

@Serializable
data class PortableAutomationPolicy(
    val mode: String,
    val density: String,
    val customImageCount: Int,
    val dailyImageLimit: Int,
    val preGenerateChapters: Int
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
        policy: IllustrationAutomationPolicy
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
                dailyImageLimit = policy.dailyImageLimit,
                preGenerateChapters = policy.preGenerateChapters
            )
        )
        return json.encodeToString(snapshot)
    }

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
