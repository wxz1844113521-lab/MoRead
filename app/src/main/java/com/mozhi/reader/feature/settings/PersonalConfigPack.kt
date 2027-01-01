package com.mozhi.reader.feature.settings

import com.mozhi.reader.core.illustration.vision.CharacterCardMeta
import com.mozhi.reader.core.illustration.vision.InlineArtTweakPreset
import com.mozhi.reader.core.illustration.vision.StoryLookPatch
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageProviderProfile
import com.mozhi.reader.core.speech.TtsApiProvider
import com.mozhi.reader.core.speech.TtsEngineMode
import com.mozhi.reader.core.speech.TtsSettings
import com.mozhi.reader.core.speech.TtsSynthesisGranularity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

@Serializable
data class StylePresetPackSection(
    val globalStyleId: String? = null,
    val bookStyleOverrides: Map<String, String> = emptyMap(),
    val presets: List<StylePreset> = emptyList()
)

@Serializable
data class PersonalVoiceEntry(
    val voiceId: String,
    val displayName: String,
    val tags: String = "",
    val gender: String = "UNSPECIFIED",
    val providerHint: String = "",
    val extraJson: String = "",
    val pinned: Boolean = false,
    val sortOrder: Int = 0
)

@Serializable
data class PersonalTtsPreferences(
    val engineMode: String = TtsEngineMode.SYSTEM.name,
    val systemEnginePackage: String = "",
    val systemLanguageTag: String = "",
    val systemVoiceName: String = "",
    val systemRate: Float = 1f,
    val systemPitch: Float = 1f,
    val aiVoiceId: String = "",
    val aiSpeed: Float = 1f,
    val aiVolume: Float = 1f,
    val aiPitch: Int = 0,
    val aiProvider: String = TtsApiProvider.MINIMAX_CN.name,
    val aiBaseUrl: String = "",
    val aiGroupId: String = "",
    val aiModel: String = "",
    val allowAudioMixing: Boolean = false,
    val trimSilence: Boolean = true,
    val synthesisGranularity: String = TtsSynthesisGranularity.PARAGRAPH.name,
    val maxSynthesisChars: Int = 400,
    val synthesisConcurrency: Int = 2,
    val retryCount: Int = 2,
    val prefetchCount: Int = 3,
    val systemVolumeCompensation: Float = 1f,
    val audiobookEnginePolicy: String = "NARRATOR_SYSTEM_CHARACTERS_AI"
)

@Serializable
data class PersonalImagePresetEntry(
    val id: String,
    val name: String,
    val provider: ImageApiProvider,
    val profile: ImageProviderProfile
)

@Serializable
data class PersonalConfigPack(
    val format: String = PersonalConfigPackCodec.FORMAT_ID,
    val schemaVersion: Int = PersonalConfigPackCodec.SCHEMA_VERSION,
    val exportedAt: Long = 0L,
    val includesSecrets: Boolean = false,
    val stylePresets: StylePresetPackSection? = null,
    val customTweakTags: List<InlineArtTweakPreset> = emptyList(),
    val characterCards: Map<String, Map<String, CharacterCardMeta>> = emptyMap(),
    val storyLooks: Map<String, Map<String, StoryLookPatch>> = emptyMap(),
    val voices: List<PersonalVoiceEntry> = emptyList(),
    val ttsPreferences: PersonalTtsPreferences? = null,
    val imagePresets: List<PersonalImagePresetEntry> = emptyList(),
    val activeImagePresetId: String? = null,
    val apiSecrets: Map<String, String>? = null
)

data class PersonalConfigSummary(
    val styleCount: Int = 0,
    val tweakTagCount: Int = 0,
    val characterCardCount: Int = 0,
    val storyLookCount: Int = 0,
    val voiceCount: Int = 0,
    val imagePresetCount: Int = 0,
    val hasTtsPrefs: Boolean = false,
    val includesSecrets: Boolean = false,
    val secretCount: Int = 0
)

/**
 * Pure JSON encoder, sanitizer, decoder and safe-merge engine for user personal configuration packs.
 * Defaults to strict secret stripping so exported packs can be shared safely.
 */
object PersonalConfigPackCodec {
    const val FORMAT_ID = "moread-personal-config"
    const val SCHEMA_VERSION = 1

    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true; prettyPrint = true }
    private val compactJson = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    private val secretKeyPattern = Regex(
        "(api[_-]?key|access[_-]?key|auth[_-]?key|client[_-]?key|secret[_-]?key|private[_-]?key|" +
            "access[_-]?token|auth[_-]?token|refresh[_-]?token|id[_-]?token|session[_-]?token|" +
            "user[_-]?token|bot[_-]?token|nai[_-]?token|hf[_-]?token|csrf[_-]?token|api[_-]?token|" +
            "phpsessid|php[_-]?sess[_-]?id|pixiv[_-]?cookie|set[_-]?cookie|^cookie$|" +
            "bearer|secret|password|passwd|authorization|credential|^(?:x[_-]?)?token$|^pwd$|^key$)",
        RegexOption.IGNORE_CASE
    )
    private val secretQueryParamNames = setOf(
        "api_key", "apikey", "api-key", "x-api-key", "x_api_key", "key", "token",
        "access_token", "access-token", "auth_token", "auth-token", "client_secret",
        "auth", "secret", "password", "passwd", "pwd", "phpsessid", "php_sess_id", "cookie"
    )
    private val benignTokenFieldNames = setOf(
        "maxtokens", "max_tokens", "prompttokens", "prompt_tokens",
        "completiontokens", "completion_tokens", "totaltokens", "total_tokens",
        "tokenbudget", "token_budget", "tokenlimit", "token_limit", "tokenizer",
        "stop_token", "eos_token", "bos_token", "pad_token", "unk_token",
        "mask_token", "cls_token", "sep_token"
    )

    fun defaultFileName(includeSecrets: Boolean, nowMillis: Long = System.currentTimeMillis()): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date(nowMillis))
        val tag = if (includeSecrets) "with-keys" else "safe"
        return "moread-config-$tag-$stamp.json"
    }

    fun isSecretFieldName(name: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty()) return false
        val lower = clean.lowercase(Locale.ROOT)
        if (lower in benignTokenFieldNames) return false
        if (secretKeyPattern.containsMatchIn(clean)) return true
        return lower.endsWith("token") && lower != "tokenbudget"
    }

    /** Removes embedded userinfo (`user:pass@`) and sensitive query parameters from base URLs. */
    fun scrubUrlSecrets(rawUrl: String): String {
        if (rawUrl.isBlank()) return rawUrl
        val hashIndex = rawUrl.indexOf('#')
        val withoutFragment = if (hashIndex >= 0) rawUrl.substring(0, hashIndex) else rawUrl
        val fragment = if (hashIndex >= 0) rawUrl.substring(hashIndex) else ""
        val qIndex = withoutFragment.indexOf('?')
        val rawBase = if (qIndex >= 0) withoutFragment.substring(0, qIndex) else withoutFragment
        val base = rawBase.replace(Regex("""^(https?://)[^/@\s]+@""", RegexOption.IGNORE_CASE), "$1")
        if (qIndex < 0) return "$base$fragment"
        val query = withoutFragment.substring(qIndex + 1)
        val kept = query.split('&').filter { part ->
            if (part.isEmpty()) return@filter false
            val paramName = part.substringBefore('=').trim().lowercase(Locale.ROOT)
            paramName !in secretQueryParamNames
        }
        return if (kept.isEmpty()) "$base$fragment" else "$base?${kept.joinToString("&")}$fragment"
    }

    /** Deeply removes secret fields inside arbitrary JSON blobs (voice extraJson, ComfyUI workflow, etc.). */
    fun scrubJsonSecrets(raw: String): String {
        val trimmed = raw.removePrefix("\uFEFF").trim()
        if (trimmed.isEmpty() || (!trimmed.startsWith("{") && !trimmed.startsWith("["))) return raw
        val parsed = runCatching { compactJson.parseToJsonElement(trimmed) }.getOrNull() ?: return raw
        return compactJson.encodeToString(JsonElement.serializer(), stripSecretKeys(parsed))
    }

    private fun stripSecretKeys(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> buildJsonObject {
            element.forEach { (key, value) ->
                if (!isSecretFieldName(key)) put(key, stripSecretKeys(value))
            }
        }
        is JsonArray -> buildJsonArray {
            element.forEach { add(stripSecretKeys(it)) }
        }
        else -> element
    }

    /** Returns a copy honoring [includeSecrets]; when false every key/token/secret field is scrubbed. */
    fun sanitize(pack: PersonalConfigPack, includeSecrets: Boolean): PersonalConfigPack {
        val pixivProviderAlias = ImageApiSettingsStore.apiKeyAlias(ImageApiProvider.PIXIV)
        val pixivPresetAliases = pack.imagePresets
            .filter { it.provider == ImageApiProvider.PIXIV }
            .mapTo(mutableSetOf()) { ImageApiSettingsStore.presetApiKeyAlias(it.id) }
        val cleanedSecrets = if (includeSecrets) {
            pack.apiSecrets
                ?.entries
                ?.mapNotNull { (k, v) ->
                    val alias = k.trim()
                    val secret = v.trim()
                    val baseAlias = alias.removeSuffix(com.mozhi.reader.core.security.ImageApiKeyPoolStore.POOL_SUFFIX)
                    val isPixivAlias = baseAlias.equals(pixivProviderAlias, ignoreCase = true) ||
                        baseAlias in pixivPresetAliases
                    if (alias.isEmpty() || secret.isEmpty() || isPixivAlias) null else alias to secret
                }
                ?.toMap()
                ?.takeIf { it.isNotEmpty() }
        } else {
            null
        }
        val cleanedVoices = if (includeSecrets) pack.voices else pack.voices.map { voice ->
            voice.copy(extraJson = scrubJsonSecrets(voice.extraJson))
        }
        val cleanedImagePresets = if (includeSecrets) pack.imagePresets else pack.imagePresets.map { preset ->
            preset.copy(
                profile = preset.profile.copy(
                    baseUrl = scrubUrlSecrets(preset.profile.baseUrl),
                    workflow = scrubJsonSecrets(preset.profile.workflow)
                )
            )
        }
        val cleanedTtsPrefs = if (includeSecrets) pack.ttsPreferences else pack.ttsPreferences?.let { prefs ->
            prefs.copy(aiBaseUrl = scrubUrlSecrets(prefs.aiBaseUrl))
        }
        return pack.copy(
            format = FORMAT_ID,
            schemaVersion = SCHEMA_VERSION,
            includesSecrets = includeSecrets && cleanedSecrets != null,
            voices = cleanedVoices,
            ttsPreferences = cleanedTtsPrefs,
            imagePresets = cleanedImagePresets,
            apiSecrets = cleanedSecrets
        )
    }

    /** Encodes [pack] into pretty JSON; strips the `apiSecrets` key completely when [includeSecrets] is false. */
    fun encode(pack: PersonalConfigPack, includeSecrets: Boolean = false): String {
        val sanitized = sanitize(pack, includeSecrets)
        val encoded = json.encodeToJsonElement(PersonalConfigPack.serializer(), sanitized).jsonObject
        val finalObject = if (includeSecrets && sanitized.apiSecrets != null) {
            encoded
        } else {
            buildJsonObject {
                encoded.forEach { (key, value) ->
                    if (key != "apiSecrets") put(key, value)
                }
            }
        }
        return json.encodeToString(JsonElement.serializer(), finalObject)
    }

    fun decode(rawJson: String): PersonalConfigPack {
        val trimmed = rawJson.removePrefix("\uFEFF").trim()
        require(trimmed.isNotEmpty()) { "Config pack JSON is empty" }
        val decoded = runCatching {
            val element = json.parseToJsonElement(trimmed)
            require(element is JsonObject) { "Root element must be a JSON object" }
            json.decodeFromJsonElement(PersonalConfigPack.serializer(), element)
        }.getOrElse { error ->
            throw IllegalArgumentException("Invalid config pack JSON: ${error.message ?: "parse error"}")
        }
        require(decoded.format == FORMAT_ID) { "Unsupported config pack format: ${decoded.format}" }
        require(decoded.schemaVersion in 1..SCHEMA_VERSION) {
            "Unsupported config pack schemaVersion: ${decoded.schemaVersion}"
        }
        return sanitize(decoded, includeSecrets = decoded.includesSecrets)
    }

    fun summarize(pack: PersonalConfigPack): PersonalConfigSummary = PersonalConfigSummary(
        styleCount = pack.stylePresets?.presets?.size ?: 0,
        tweakTagCount = pack.customTweakTags.size,
        characterCardCount = pack.characterCards.values.sumOf { it.size },
        storyLookCount = pack.storyLooks.values.sumOf { it.size },
        voiceCount = pack.voices.size,
        imagePresetCount = pack.imagePresets.size,
        hasTtsPrefs = pack.ttsPreferences != null,
        includesSecrets = pack.includesSecrets && !pack.apiSecrets.isNullOrEmpty(),
        secretCount = if (pack.includesSecrets) pack.apiSecrets?.size ?: 0 else 0
    )

    /** Safe merge: preserves existing entries/sections omitted by [incoming] and never deletes local secrets. */
    fun merge(
        existing: PersonalConfigPack,
        incoming: PersonalConfigPack,
        applySecrets: Boolean = incoming.includesSecrets
    ): PersonalConfigPack {
        val mergedStyles = incoming.stylePresets?.let { next ->
            val prev = existing.stylePresets
            val byId = linkedMapOf<String, StylePreset>()
            prev?.presets.orEmpty().forEach { byId[it.id] = it }
            next.presets.forEach { byId[it.id] = it }
            StylePresetPackSection(
                globalStyleId = next.globalStyleId ?: prev?.globalStyleId,
                bookStyleOverrides = prev?.bookStyleOverrides.orEmpty() + next.bookStyleOverrides,
                presets = byId.values.toList()
            )
        } ?: existing.stylePresets
        val mergedTweaks = linkedMapOf<String, InlineArtTweakPreset>().apply {
            existing.customTweakTags.forEach { put(it.id, it) }
            incoming.customTweakTags.forEach { put(it.id, it) }
        }.values.toList()
        val mergedCards = existing.characterCards.mapValues { it.value.toMutableMap() }.toMutableMap().apply {
            incoming.characterCards.forEach { (book, entries) ->
                getOrPut(book) { mutableMapOf() }.putAll(entries)
            }
        }
        val mergedLooks = existing.storyLooks.mapValues { it.value.toMutableMap() }.toMutableMap().apply {
            incoming.storyLooks.forEach { (book, entries) ->
                getOrPut(book) { mutableMapOf() }.putAll(entries)
            }
        }
        val mergedVoices = linkedMapOf<Pair<String, String>, PersonalVoiceEntry>().apply {
            existing.voices.forEach { put(it.providerHint.lowercase() to it.voiceId.lowercase(), it) }
            incoming.voices.forEach { put(it.providerHint.lowercase() to it.voiceId.lowercase(), it) }
        }.values.toList()
        val mergedImagePresets = linkedMapOf<String, PersonalImagePresetEntry>().apply {
            existing.imagePresets.forEach { put(it.id, it) }
            incoming.imagePresets.forEach { put(it.id, it) }
        }.values.toList()
        val mergedSecrets = when {
            applySecrets && !incoming.apiSecrets.isNullOrEmpty() ->
                existing.apiSecrets.orEmpty() + incoming.apiSecrets.filterValues { it.isNotBlank() }
            else -> existing.apiSecrets
        }
        return PersonalConfigPack(
            format = FORMAT_ID,
            schemaVersion = SCHEMA_VERSION,
            exportedAt = maxOf(existing.exportedAt, incoming.exportedAt),
            includesSecrets = !mergedSecrets.isNullOrEmpty(),
            stylePresets = mergedStyles,
            customTweakTags = mergedTweaks,
            characterCards = mergedCards,
            storyLooks = mergedLooks,
            voices = mergedVoices,
            ttsPreferences = incoming.ttsPreferences ?: existing.ttsPreferences,
            imagePresets = mergedImagePresets,
            activeImagePresetId = incoming.activeImagePresetId ?: existing.activeImagePresetId,
            apiSecrets = mergedSecrets?.takeIf { it.isNotEmpty() }
        )
    }

    fun TtsSettings.toPackPreferences(): PersonalTtsPreferences = PersonalTtsPreferences(
        engineMode = engineMode.name,
        systemEnginePackage = systemEnginePackage,
        systemLanguageTag = systemLanguageTag,
        systemVoiceName = systemVoiceName,
        systemRate = systemRate,
        systemPitch = systemPitch,
        aiVoiceId = aiVoiceId,
        aiSpeed = aiSpeed,
        aiVolume = aiVolume,
        aiPitch = aiPitch,
        aiProvider = aiProvider.name,
        aiBaseUrl = aiBaseUrl,
        aiGroupId = aiGroupId,
        aiModel = aiModel,
        allowAudioMixing = allowAudioMixing,
        trimSilence = trimSilence,
        synthesisGranularity = synthesisGranularity.name,
        maxSynthesisChars = maxSynthesisChars,
        synthesisConcurrency = synthesisConcurrency,
        retryCount = retryCount,
        prefetchCount = prefetchCount,
        systemVolumeCompensation = systemVolumeCompensation,
        audiobookEnginePolicy = audiobookEnginePolicy
    )

    private fun Float.safeCoerceIn(min: Float, max: Float, fallback: Float): Float =
        if (isFinite()) coerceIn(min, max) else fallback

    fun PersonalTtsPreferences.applyTo(current: TtsSettings): TtsSettings = current.copy(
        engineMode = TtsEngineMode.entries.firstOrNull { it.name == engineMode } ?: current.engineMode,
        systemEnginePackage = systemEnginePackage,
        systemLanguageTag = systemLanguageTag,
        systemVoiceName = systemVoiceName,
        systemRate = systemRate.safeCoerceIn(0.5f, 2f, current.systemRate),
        systemPitch = systemPitch.safeCoerceIn(0.5f, 2f, current.systemPitch),
        aiVoiceId = aiVoiceId,
        aiSpeed = aiSpeed.safeCoerceIn(0.5f, 2f, current.aiSpeed),
        aiVolume = aiVolume.safeCoerceIn(0f, 2f, current.aiVolume),
        aiPitch = aiPitch.coerceIn(-12, 12),
        aiProvider = TtsApiProvider.entries.firstOrNull { it.name == aiProvider } ?: current.aiProvider,
        aiBaseUrl = aiBaseUrl,
        aiGroupId = aiGroupId,
        aiModel = aiModel,
        allowAudioMixing = allowAudioMixing,
        trimSilence = trimSilence,
        synthesisGranularity = TtsSynthesisGranularity.entries.firstOrNull { it.name == synthesisGranularity }
            ?: current.synthesisGranularity,
        maxSynthesisChars = maxSynthesisChars.coerceIn(80, 2_000),
        synthesisConcurrency = synthesisConcurrency.coerceIn(1, 4),
        retryCount = retryCount.coerceIn(0, 5),
        prefetchCount = prefetchCount.coerceIn(0, 10),
        systemVolumeCompensation = systemVolumeCompensation.safeCoerceIn(0.25f, 2f, current.systemVolumeCompensation),
        audiobookEnginePolicy = audiobookEnginePolicy
    )
}
