package com.mozhi.reader.core.speech

import com.mozhi.reader.ai.audiobook.resolveAudiobookRole
import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.library.AudiobookEngine
import com.mozhi.reader.core.library.AudiobookRoleKind

/**
 * 点句朗读最终使用的音色。`roleId` 非空表示这句话命中了本书的有声书角色，
 * 用户在浮条里换音色时应写回该角色，下次同一人物直接复用。
 */
data class TapVoiceSelection(
    val engine: AudiobookEngine,
    val voiceId: String,
    val speakerName: String,
    val roleId: Long? = null,
    val matchedRole: Boolean = false
)

/**
 * 选音色优先级：当前句说话人 → 本书旁白 → 听书默认音色。
 * 说话人识别置信度不足时 [TapSentence.speaker] 已是 null，这里不需要再判一次。
 */
object TapSentenceVoiceResolver {

    const val NARRATOR_LABEL = TapVoiceRoleNames.NARRATOR

    fun resolve(
        speaker: String?,
        roles: List<AudiobookRoleEntity>,
        settings: TtsSettings,
        characterKey: String? = null
    ): TapVoiceSelection {
        val explicitlyBound = characterKey?.let { key -> roles.singleOrNull { it.characterKey == key } }
        val character = (explicitlyBound ?: speaker?.let { name -> resolveAudiobookRole(roles, name) })
            ?.takeIf { it.kind == AudiobookRoleKind.CHARACTER.name }
            ?.takeIf { it.voiceId.isNotBlank() }
        if (character != null) {
            return TapVoiceSelection(
                engine = character.engineOrDefault(),
                voiceId = character.voiceId,
                speakerName = character.name.ifBlank { speaker.orEmpty() },
                roleId = character.id,
                matchedRole = true
            )
        }
        val narrator = roles.firstOrNull {
            it.kind == AudiobookRoleKind.NARRATOR.name && it.voiceId.isNotBlank()
        }
        if (narrator != null) {
            return TapVoiceSelection(
                engine = narrator.engineOrDefault(),
                voiceId = narrator.voiceId,
                speakerName = speaker?.takeIf(String::isNotBlank) ?: NARRATOR_LABEL,
                roleId = narrator.id,
                matchedRole = true
            )
        }
        val system = settings.engineMode == TtsEngineMode.SYSTEM
        return TapVoiceSelection(
            engine = if (system) AudiobookEngine.SYSTEM else AudiobookEngine.AI,
            voiceId = if (system) "" else settings.aiVoiceId,
            speakerName = speaker?.takeIf(String::isNotBlank) ?: NARRATOR_LABEL
        )
    }
}

internal fun AudiobookRoleEntity.engineOrDefault(): AudiobookEngine =
    AudiobookEngine.entries.firstOrNull { it.name == engine } ?: AudiobookEngine.AI

/** 点句换音色写回角色时用的名字规则，与选角时的“旁白”口径保持一致。 */
object TapVoiceRoleNames {
    const val NARRATOR = "旁白"
    private val nameSeparators = Regex("[\\s·•._—-]")

    /** 角色名或别名命中即可，避免同一人物因为写法不同被建成两条。 */
    fun matches(roleName: String, aliases: String, target: String): Boolean {
        val normalized = normalize(target)
        if (normalized.isEmpty()) return false
        return (sequenceOf(roleName) + aliases.split(',', '，', ';', '；').asSequence())
            .map(String::trim)
            .filter(String::isNotEmpty)
            .any { normalize(it) == normalized }
    }

    private fun normalize(value: String): String = value
        .lowercase()
        .replace(nameSeparators, "")
}
