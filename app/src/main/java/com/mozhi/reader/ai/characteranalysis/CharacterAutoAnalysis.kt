package com.mozhi.reader.ai.characteranalysis

import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.BackgroundLlmGate
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.client.LlmJsonResponseDiagnostics
import com.mozhi.reader.ai.client.ThinkingBlockStripper
import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.core.characteranalysis.CharacterRole
import com.mozhi.reader.core.characteranalysis.SuggestionFields
import com.mozhi.reader.core.database.entity.ModelRole
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

data class AnalysisChapter(val index: Int, val title: String, val text: String)

data class CharacterProfile(
    val key: String,
    val name: String,
    val description: String,
    val appearance: String,
    val appearanceLocked: Boolean
)

data class RawCharacterSuggestion(
    val characterKey: String?,
    val name: String,
    val field: String,
    val oldValue: String,
    val newValue: String,
    val appearanceTags: String = ""
)

data class CharacterRoleAssignment(
    val name: String,
    val role: CharacterRole,
    val characterKey: String? = null
)

data class CharacterAnalysisResult(
    val suggestions: List<RawCharacterSuggestion> = emptyList(),
    val roles: List<CharacterRoleAssignment> = emptyList()
)

fun interface CharacterAnalyzer {
    suspend fun analyze(chapters: List<AnalysisChapter>, existing: List<CharacterProfile>): CharacterAnalysisResult
}

/** Text-model analyzer that turns finished chapters into field-level profile suggestions and role labels. */
class NovelAiCharacterAnalyzer(
    private val clients: AiClientFactory,
    private val gate: BackgroundLlmGate = BackgroundLlmGate.shared
) : CharacterAnalyzer {
    override suspend fun analyze(chapters: List<AnalysisChapter>, existing: List<CharacterProfile>): CharacterAnalysisResult {
        require(chapters.isNotEmpty())
        val system = "You extract character profile updates and narrative roles from supplied novel chapters. " +
            "Return only JSON: {\"suggestions\":[{\"key\":\"existing key or empty string\",\"name\":\"character name\"," +
            "\"field\":\"appearance|description\",\"value\":\"concise Chinese description\"," +
            "\"appearanceTags\":\"only when field=appearance: concise lowercase English Danbooru tags for hair/eyes/build/outfit, empty string otherwise\"}]," +
            "\"roles\":[{\"key\":\"existing key or empty string\",\"name\":\"character name\",\"role\":\"protagonist|supporting\"}]}. " +
            "Only use facts explicitly present in the supplied chapters; never invent or infer from missing text. " +
            "Use an existing key when the character matches a supplied profile, otherwise an empty key for a new character. " +
            "Never suggest appearance changes for a profile marked locked=true. " +
            "Ignore one-off passersby, unnamed guards, and minor cameo characters: only extract a character when the chapters give " +
            "explicit appearance or clothing details, or the character has a continuing role in the plot. " +
            "For characters that already have a profile, report only substantive appearance or clothing changes; " +
            "do not repeatedly push description updates for ordinary plot progress or minor realm/level fluctuations. " +
            "Only suggest fields whose value actually changes or is newly learned. Return an empty suggestions list when nothing is new. " +
            "For roles, classify each recurring or important character that appears in the supplied chapters and every existing profile by narrative importance: " +
            "protagonist for main characters who drive the plot, supporting for secondary characters; omit one-off walk-ons. " +
            "Include each character once in roles; return an empty roles list only when no character is found."
        val user = buildString {
            appendLine("Existing profiles:")
            if (existing.isEmpty()) appendLine("- none")
            existing.forEach { profile ->
                appendLine("- key=${profile.key}; name=${profile.name}; locked=${profile.appearanceLocked}; " +
                    "appearance=${profile.appearance.take(400)}; description=${profile.description.take(400)}")
            }
            chapters.forEach { chapter ->
                appendLine()
                appendLine("Chapter ${chapter.index}: ${chapter.title}")
                appendLine(chapter.text.take(24_000))
            }
        }
        val chat = clients.forRole(ModelRole.CHEAP)
        val result = gate.run {
            chat.client.chat(listOf(ChatMessage(ChatRole.SYSTEM, system), ChatMessage(ChatRole.USER, user)),
                chat.options.copy(reasoning = null))
        }
        return parseCharacterAnalysis(existing, result)
    }
}

@Serializable
private data class SuggestionResponse(
    val suggestions: List<SuggestionItem> = emptyList(),
    val roles: List<RoleItem> = emptyList()
)
@Serializable
private data class SuggestionItem(
    val key: String = "",
    val name: String = "",
    val field: String = "",
    val value: String = "",
    val appearanceTags: String = ""
)
@Serializable
private data class RoleItem(val key: String = "", val name: String = "", val role: String = "")

internal fun parseCharacterSuggestions(existing: List<CharacterProfile>, result: String): List<RawCharacterSuggestion> =
    parseCharacterAnalysis(existing, result).suggestions

internal fun parseCharacterRoles(existing: List<CharacterProfile>, result: String): List<CharacterRoleAssignment> =
    parseCharacterAnalysis(existing, result).roles

internal fun parseCharacterAnalysis(existing: List<CharacterProfile>, result: String): CharacterAnalysisResult {
    val raw = extractAnalysisJsonPayload(result)
    val response = try {
        analysisJson.decodeFromString<SuggestionResponse>(raw)
    } catch (error: IllegalArgumentException) {
        throw IllegalArgumentException(LlmJsonResponseDiagnostics.diagnose(result).userMessage, error)
    }
    val byKey = existing.associateBy { it.key }
    val byName = existing.groupBy { it.name.trim() }
    fun resolveProfile(key: String, name: String): CharacterProfile? {
        val trimmedKey = key.trim()
        if (trimmedKey.isNotEmpty()) return byKey[trimmedKey]
        return byName[name.trim()]?.singleOrNull()
    }
    val suggestions = response.suggestions.mapNotNull { item ->
        val field = item.field.trim().lowercase()
        if (field !in SuggestionFields.all) return@mapNotNull null
        val value = item.value.trim().take(2_000)
        if (value.isEmpty()) return@mapNotNull null
        val profile = resolveProfile(item.key, item.name)
        if (profile != null && field == SuggestionFields.APPEARANCE && profile.appearanceLocked) return@mapNotNull null
        val name = profile?.name ?: item.name.trim().take(80)
        if (name.isEmpty()) return@mapNotNull null
        val old = when (field) {
            SuggestionFields.APPEARANCE -> profile?.appearance.orEmpty()
            else -> profile?.description.orEmpty()
        }
        if (old == value) return@mapNotNull null
        val tags = if (field == SuggestionFields.APPEARANCE) {
            item.appearanceTags.trim().take(2_000).takeUnless { it.containsHan() }.orEmpty()
        } else {
            ""
        }
        RawCharacterSuggestion(profile?.key, name, field, old, value, tags)
    }.distinctBy { Triple(it.characterKey, it.name, it.field) }.take(50)
    val roles = response.roles.mapNotNull { item ->
        val role = CharacterRole.fromWire(item.role) ?: return@mapNotNull null
        val profile = resolveProfile(item.key, item.name)
        val name = profile?.name ?: item.name.trim().take(80)
        if (name.isEmpty()) return@mapNotNull null
        CharacterRoleAssignment(name, role, profile?.key)
    }.distinctBy { it.characterKey?.takeIf(String::isNotBlank) ?: it.name }.take(100)
    return CharacterAnalysisResult(suggestions, roles)
}

private fun extractAnalysisJsonPayload(result: String): String {
    val stripped = ThinkingBlockStripper.strip(result).trim()
    val fenced = Regex("""```(?:json)?\s*([\s\S]*?)\s*```""", RegexOption.IGNORE_CASE).find(stripped)
    val candidate = fenced?.groupValues?.get(1)?.trim() ?: stripped
    if (candidate.startsWith('{') && candidate.endsWith('}')) return candidate
    val firstBrace = candidate.indexOf('{')
    val lastBrace = candidate.lastIndexOf('}')
    return if (firstBrace >= 0 && lastBrace > firstBrace) {
        candidate.substring(firstBrace, lastBrace + 1).trim()
    } else {
        candidate
    }
}

private val analysisJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
