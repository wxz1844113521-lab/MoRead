package com.mozhi.reader.ai.characteranalysis

import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.client.LlmJsonResponseDiagnostics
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
    val newValue: String
)

fun interface CharacterAnalyzer {
    suspend fun analyze(chapters: List<AnalysisChapter>, existing: List<CharacterProfile>): List<RawCharacterSuggestion>
}

/** Text-model analyzer that turns finished chapters into field-level profile suggestions. */
class NovelAiCharacterAnalyzer(private val clients: AiClientFactory) : CharacterAnalyzer {
    override suspend fun analyze(chapters: List<AnalysisChapter>, existing: List<CharacterProfile>): List<RawCharacterSuggestion> {
        require(chapters.isNotEmpty())
        val system = "You extract character profile updates from supplied novel chapters. " +
            "Return only JSON: {\"suggestions\":[{\"key\":\"existing key or empty string\",\"name\":\"character name\"," +
            "\"field\":\"appearance|description\",\"value\":\"concise Chinese description\"}]}. " +
            "Only use facts explicitly present in the supplied chapters; never invent or infer from missing text. " +
            "Use an existing key when the character matches a supplied profile, otherwise an empty key for a new character. " +
            "Never suggest appearance changes for a profile marked locked=true. " +
            "Only suggest fields whose value actually changes or is newly learned. Return an empty list when nothing is new."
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
        val result = chat.client.chat(listOf(ChatMessage(ChatRole.SYSTEM, system), ChatMessage(ChatRole.USER, user)),
            chat.options.copy(reasoning = null))
        return parseCharacterSuggestions(existing, result)
    }
}

@Serializable
private data class SuggestionResponse(val suggestions: List<SuggestionItem> = emptyList())
@Serializable
private data class SuggestionItem(val key: String = "", val name: String = "", val field: String = "", val value: String = "")

internal fun parseCharacterSuggestions(existing: List<CharacterProfile>, result: String): List<RawCharacterSuggestion> {
    val raw = result.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
    val response = try {
        analysisJson.decodeFromString<SuggestionResponse>(raw)
    } catch (error: IllegalArgumentException) {
        throw IllegalArgumentException(LlmJsonResponseDiagnostics.diagnose(result).userMessage, error)
    }
    val byKey = existing.associateBy { it.key }
    val byName = existing.associateBy { it.name.trim() }
    return response.suggestions.mapNotNull { item ->
        val field = item.field.trim()
        if (field !in SuggestionFields.all) return@mapNotNull null
        val value = item.value.trim().take(2_000)
        if (value.isEmpty()) return@mapNotNull null
        val profile = item.key.trim().takeIf(String::isNotEmpty)?.let { byKey[it] }
            ?: byName[item.name.trim()]
        if (profile != null && field == SuggestionFields.APPEARANCE && profile.appearanceLocked) return@mapNotNull null
        val name = profile?.name ?: item.name.trim().take(80)
        if (name.isEmpty()) return@mapNotNull null
        val old = when (field) {
            SuggestionFields.APPEARANCE -> profile?.appearance.orEmpty()
            else -> profile?.description.orEmpty()
        }
        if (old == value) return@mapNotNull null
        RawCharacterSuggestion(profile?.key, name, field, old, value)
    }.distinctBy { Triple(it.characterKey, it.name, it.field) }.take(50)
}

private val analysisJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
