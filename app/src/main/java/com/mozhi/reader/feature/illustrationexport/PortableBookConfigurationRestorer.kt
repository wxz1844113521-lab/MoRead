package com.mozhi.reader.feature.illustrationexport

import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreSource
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.lorebook.SelectiveLogic
import com.mozhi.reader.ai.media.LookAttribute
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.RecipeGenerationParameters
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationDensity
import com.mozhi.reader.feature.illustrationexport.portable.PortableBookConfiguration
import com.mozhi.reader.feature.illustrationexport.portable.PortableGenerationPreset
import java.util.Locale
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

enum class PortableConfigurationErrorCode {
    MALFORMED_JSON,
    INVALID_CONTENT,
    UNSUPPORTED_SCHEMA_VERSION
}

class PortableConfigurationException(
    val code: PortableConfigurationErrorCode,
    message: String,
    val schemaVersion: Int? = null
) : IllegalArgumentException(message)

data class PortableConfigurationRestoreResult(
    val summary: PortableConfigurationPreviewSummary,
    val appliedCount: Int
)

/**
 * Parses portable configuration snapshots across schema v1/v2/v3 and maps them to domain models.
 * All parsing and validation is pure so the same code can be unit tested without Android dependencies.
 */
object PortableBookConfigurationRestorer {
    const val MIN_SCHEMA_VERSION = 1
    const val MAX_SCHEMA_VERSION = PortableBookConfigurationSnapshot.SCHEMA_VERSION

    private val parsingJson = Json {
        ignoreUnknownKeys = true
        isLenient = false
        encodeDefaults = true
        explicitNulls = false
    }

    private const val MAX_STYLE_LENGTH = 8_000
    private const val MAX_LOOK_TEXT_LENGTH = 12_000

    fun parse(source: String): PortableBookConfigurationSnapshot {
        if (source.isBlank()) {
            throw PortableConfigurationException(
                PortableConfigurationErrorCode.MALFORMED_JSON,
                "Configuration JSON is empty."
            )
        }
        val parsedRoot = try {
            Json.parseToJsonElement(source)
        } catch (error: Exception) {
            throw PortableConfigurationException(
                PortableConfigurationErrorCode.MALFORMED_JSON,
                "Configuration JSON is malformed."
            )
        }
        val root = parsedRoot as? JsonObject ?: throw PortableConfigurationException(
            PortableConfigurationErrorCode.MALFORMED_JSON,
            "Configuration JSON root must be an object."
        )
        val version = resolveSchemaVersion(root)
        val patched = JsonObject(root + ("schemaVersion" to JsonPrimitive(version)))
        val decoded = try {
            parsingJson.decodeFromString(PortableBookConfigurationSnapshot.serializer(), patched.toString())
        } catch (error: SerializationException) {
            throw PortableConfigurationException(
                PortableConfigurationErrorCode.INVALID_CONTENT,
                "Configuration content is invalid: ${error.message?.take(240).orEmpty()}"
            )
        } catch (error: IllegalArgumentException) {
            throw PortableConfigurationException(
                PortableConfigurationErrorCode.INVALID_CONTENT,
                "Configuration content is invalid."
            )
        }
        val snapshot = decoded.copy(automation = normalizeAutomation(decoded.automation))
        validate(snapshot)
        return snapshot
    }

    private fun resolveSchemaVersion(root: JsonObject): Int {
        val element = root["schemaVersion"] ?: return MIN_SCHEMA_VERSION
        if (element is JsonNull || element !is JsonPrimitive || element.isString) {
            throw PortableConfigurationException(
                PortableConfigurationErrorCode.MALFORMED_JSON,
                "schemaVersion must be an integer."
            )
        }
        val version = element.intOrNull ?: throw PortableConfigurationException(
            PortableConfigurationErrorCode.MALFORMED_JSON,
            "schemaVersion must be an integer."
        )
        if (version !in MIN_SCHEMA_VERSION..MAX_SCHEMA_VERSION) {
            throw PortableConfigurationException(
                PortableConfigurationErrorCode.UNSUPPORTED_SCHEMA_VERSION,
                "Unsupported configuration schemaVersion=$version; supported range is $MIN_SCHEMA_VERSION..$MAX_SCHEMA_VERSION.",
                version
            )
        }
        return version
    }

    private fun normalizeAutomation(policy: PortableAutomationPolicy): PortableAutomationPolicy {
        if (!policy.density.startsWith("CUSTOM:")) return policy
        val legacyCount = policy.density.removePrefix("CUSTOM:").toIntOrNull()?.takeIf { it in 1..20 }
        return if (legacyCount == null) {
            policy
        } else {
            policy.copy(density = IllustrationDensity.CUSTOM.name, customImageCount = legacyCount)
        }
    }

    fun validate(snapshot: PortableBookConfigurationSnapshot) {
        requireValid(snapshot.schemaVersion in MIN_SCHEMA_VERSION..MAX_SCHEMA_VERSION) {
            "Unsupported configuration schemaVersion=${snapshot.schemaVersion}."
        }
        requireValid(snapshot.book.title.isNotBlank()) { "Book title is required." }
        snapshot.book.visualStyleTags.forEach { tag ->
            requireValid(tag.isNotBlank()) { "Visual style tags cannot be blank." }
        }
        snapshot.book.negativeStyleTags.forEach { tag ->
            requireValid(tag.isNotBlank()) { "Negative style tags cannot be blank." }
        }
        snapshot.book.palette.forEach { color ->
            requireValid(color.isNotBlank()) { "Palette entries cannot be blank." }
        }
        snapshot.book.generationPreset?.let(::validateGenerationPreset)
        validateCharacters(snapshot)
        validateAutomation(snapshot.automation)
        validateLore(snapshot)
        validateDirectorPresets(snapshot)
    }

    private fun validateCharacters(snapshot: PortableBookConfigurationSnapshot) {
        val characterKeys = HashSet<String>()
        val displayNames = HashSet<String>()
        val lookIds = HashSet<String>()
        val lookIdentities = HashSet<String>()
        snapshot.characters.forEach { character ->
            requireValid(character.portableKey.isNotBlank()) { "Character portableKey is required." }
            requireValid(characterKeys.add(character.portableKey)) { "Character portableKey is duplicated." }
            requireValid(character.displayName.isNotBlank()) { "Character displayName is required." }
            val normalizedName = character.displayName.trim().lowercase(Locale.ROOT)
            requireValid(displayNames.add(normalizedName)) { "Character displayName is duplicated." }
            val sinceChapters = HashSet<Int>()
            character.looks.forEach { look ->
                requireValid(look.portableId.isNotBlank()) { "Look portableId is required." }
                requireValid(lookIds.add(look.portableId)) { "Look portableId is duplicated." }
                requireValid(look.sinceChapter >= 0) { "Look sinceChapter cannot be negative." }
                requireValid(sinceChapters.add(look.sinceChapter)) { "Character looks must have distinct sinceChapter values." }
                look.untilChapterExclusive?.let { until ->
                    requireValid(until > look.sinceChapter) { "Look untilChapterExclusive must be after sinceChapter." }
                }
                requireValid(lookIdentities.add("$normalizedName\u0000${look.sinceChapter}")) {
                    "Character look identities must be unique."
                }
                look.features.forEach { (key, value) ->
                    requireValid(key.isNotBlank()) { "Look feature keys cannot be blank." }
                    requireValid(value.length <= 24_000) { "Look feature value is too long." }
                }
            }
        }
    }

    private fun validateGenerationPreset(preset: PortableGenerationPreset) {
        requireValid(preset.modelFamily.isNotBlank()) { "Generation preset modelFamily is required." }
        requireValid(preset.width in 1..4096 && preset.height in 1..4096) { "Generation preset dimensions are invalid." }
        requireValid(preset.steps in 1..200) { "Generation preset steps are invalid." }
        requireValid(preset.scale.isFinite() && preset.scale > 0.0 && preset.scale <= 30.0) {
            "Generation preset scale is invalid."
        }
        requireValid(preset.sampler.isNotBlank()) { "Generation preset sampler is required." }
        requireValid(preset.noiseSchedule.isNotBlank()) { "Generation preset noiseSchedule is required." }
        preset.qualityTags.forEach { tag -> requireValid(tag.isNotBlank()) { "Quality tags cannot be blank." } }
    }

    private fun validateAutomation(policy: PortableAutomationPolicy) {
        requireValid(runCatching { IllustrationAutomationMode.valueOf(policy.mode) }.isSuccess) {
            "Unsupported automation mode: ${policy.mode}"
        }
        requireValid(runCatching { IllustrationDensity.valueOf(policy.density) }.isSuccess) {
            "Unsupported automation density: ${policy.density}"
        }
        requireValid(policy.customImageCount in 1..20) { "customImageCount must be between 1 and 20." }
        requireValid(policy.preGenerateChapters in 0..10) { "preGenerateChapters must be between 0 and 10." }
    }

    private fun validateLore(snapshot: PortableBookConfigurationSnapshot) {
        val ids = HashSet<String>()
        snapshot.loreEntries.forEach { entry ->
            requireValid(entry.portableId.isNotBlank()) { "Lore portableId is required." }
            requireValid(ids.add(entry.portableId)) { "Lore portableId is duplicated." }
            requireValid(entry.title.isNotBlank() || entry.content.isNotBlank()) { "Lore title and content cannot both be blank." }
            requireValid(runCatching { SelectiveLogic.valueOf(entry.selectiveLogic) }.isSuccess) {
                "Unsupported lore selectiveLogic: ${entry.selectiveLogic}"
            }
            requireValid(runCatching { LoreSource.valueOf(entry.source) }.isSuccess) {
                "Unsupported lore source: ${entry.source}"
            }
        }
    }

    private fun validateDirectorPresets(snapshot: PortableBookConfigurationSnapshot) {
        val ids = HashSet<String>()
        val names = HashSet<String>()
        snapshot.directorPresets.forEach { preset ->
            requireValid(preset.id.isNotBlank()) { "Director preset id is required." }
            requireValid(preset.name.isNotBlank()) { "Director preset name is required." }
            requireValid(ids.add(preset.id)) { "Director preset id is duplicated." }
            requireValid(names.add(preset.name.trim().lowercase(Locale.ROOT))) { "Director preset name is duplicated." }
            requireValid(runCatching { DirectorModelType.valueOf(preset.targetModelType) }.isSuccess) {
                "Unsupported director preset model type: ${preset.targetModelType}"
            }
            preset.temperature?.let { value ->
                requireValid(value.isFinite() && value in 0f..5f) { "Director preset temperature is invalid." }
            }
            preset.topP?.let { value ->
                requireValid(value.isFinite() && value in 0f..1f) { "Director preset topP is invalid." }
            }
            preset.maxTokens?.let { value -> requireValid(value in 1..200_000) { "Director preset maxTokens is invalid." } }
        }
    }

    fun materializeStyle(book: PortableBookConfiguration): StyleSpec {
        val visualTags = book.visualStyleTags.distinct()
        val preset = book.generationPreset
        val natural = visualTags.joinToString(", ").take(MAX_STYLE_LENGTH)
        val tags = if (preset != null) {
            preset.qualityTags.distinct().joinToString(", ").take(MAX_STYLE_LENGTH)
        } else {
            visualTags.joinToString(", ").take(MAX_STYLE_LENGTH)
        }
        val negative = book.negativeStyleTags.distinct().joinToString(", ").take(MAX_STYLE_LENGTH)
        return StyleSpec(
            presetId = "portable",
            natural = natural,
            tags = tags,
            negative = negative,
            generation = preset?.let { value ->
                RecipeGenerationParameters(steps = value.steps, sampler = value.sampler, scale = value.scale.toFloat())
            },
            size = preset?.let { value -> "${value.width}x${value.height}" },
            schemaVersion = 2
        )
    }

    fun materializeAutomation(policy: PortableAutomationPolicy): IllustrationAutomationPolicy {
        val mode = try {
            IllustrationAutomationMode.valueOf(policy.mode)
        } catch (error: IllegalArgumentException) {
            throw PortableConfigurationException(
                PortableConfigurationErrorCode.INVALID_CONTENT,
                "Unsupported automation mode: ${policy.mode}"
            )
        }
        val density = try {
            IllustrationDensity.valueOf(policy.density)
        } catch (error: IllegalArgumentException) {
            throw PortableConfigurationException(
                PortableConfigurationErrorCode.INVALID_CONTENT,
                "Unsupported automation density: ${policy.density}"
            )
        }
        return IllustrationAutomationPolicy(
            mode = mode,
            density = density,
            customImageCount = policy.customImageCount,
            preGenerateChapters = policy.preGenerateChapters,
            // Immersive mode was validated before export; the portable snapshot does not carry the consent flag.
            immersiveAuthorized = mode == IllustrationAutomationMode.IMMERSIVE
        )
    }

    fun materializeLooks(snapshot: PortableBookConfigurationSnapshot): List<LookSpec> {
        val result = mutableListOf<LookSpec>()
        snapshot.characters.forEach { character ->
            character.looks.forEach { look ->
                val attributes = look.features.entries
                    .filter { it.key.startsWith("attribute-") }
                    .sortedBy { entry -> entry.key.removePrefix("attribute-").toIntOrNull() ?: Int.MAX_VALUE }
                    .map { entry -> parseAttribute(entry.value) }
                result += LookSpec(
                    id = "portable-${look.portableId}",
                    characterKey = character.displayName,
                    name = look.label,
                    sinceChapter = look.sinceChapter,
                    natural = look.features["appearance"].orEmpty().take(MAX_LOOK_TEXT_LENGTH),
                    tags = look.features["tags"].orEmpty().take(MAX_LOOK_TEXT_LENGTH),
                    attributes = attributes,
                    source = "manual"
                )
            }
        }
        return result
    }

    private fun parseAttribute(raw: String): LookAttribute {
        val separator = raw.indexOf(": ")
        return if (separator >= 0) {
            LookAttribute(label = raw.substring(0, separator), value = raw.substring(separator + 2))
        } else {
            LookAttribute(label = "", value = raw)
        }
    }

    fun materializeLore(entries: List<PortableLoreEntry>, bookId: Long): List<LoreEntry> =
        entries.map { entry ->
            val logic = try {
                SelectiveLogic.valueOf(entry.selectiveLogic)
            } catch (error: IllegalArgumentException) {
                throw PortableConfigurationException(
                    PortableConfigurationErrorCode.INVALID_CONTENT,
                    "Unsupported lore selectiveLogic: ${entry.selectiveLogic}"
                )
            }
            val source = try {
                LoreSource.valueOf(entry.source)
            } catch (error: IllegalArgumentException) {
                throw PortableConfigurationException(
                    PortableConfigurationErrorCode.INVALID_CONTENT,
                    "Unsupported lore source: ${entry.source}"
                )
            }
            LoreEntry(
                id = entry.portableId,
                title = entry.title,
                scope = LoreScope.BOOK,
                bookId = bookId,
                isConstant = entry.isConstant,
                enabled = entry.enabled,
                keys = entry.keys,
                secondaryKeys = entry.secondaryKeys,
                selectiveLogic = logic,
                useRegex = entry.useRegex,
                order = entry.order,
                content = entry.content,
                source = source
            )
        }

    fun materializeDirectorPresets(presets: List<PortableDirectorPreset>): List<DirectorPreset> =
        presets.map { preset ->
            val modelType = try {
                DirectorModelType.valueOf(preset.targetModelType)
            } catch (error: IllegalArgumentException) {
                throw PortableConfigurationException(
                    PortableConfigurationErrorCode.INVALID_CONTENT,
                    "Unsupported director preset model type: ${preset.targetModelType}"
                )
            }
            DirectorPreset(
                id = preset.id,
                name = preset.name,
                targetModelType = modelType,
                systemPrompt = preset.systemPrompt,
                prefill = preset.prefill,
                temperature = preset.temperature,
                topP = preset.topP,
                maxTokens = preset.maxTokens,
                qualityPrefix = preset.qualityPrefix,
                negativePrompt = preset.negativePrompt,
                builtIn = false,
                version = preset.version
            )
        }

    private fun requireValid(condition: Boolean, message: () -> String) {
        if (!condition) {
            throw PortableConfigurationException(PortableConfigurationErrorCode.INVALID_CONTENT, message())
        }
    }
}