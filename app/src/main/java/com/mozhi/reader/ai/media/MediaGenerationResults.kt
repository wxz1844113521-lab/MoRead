package com.mozhi.reader.ai.media

import java.security.MessageDigest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class AgentMediaResult(
    val status: String = "ok",
    @SerialName("media_kind") val mediaKind: String,
    @SerialName("media_id") val mediaId: Long? = null,
    val path: String,
    @SerialName("media_type") val mediaType: String? = null,
    val message: String
) {
    fun encode(): String = codec.encodeToString(serializer(), this)

    companion object {
        private val codec = Json { ignoreUnknownKeys = true }
        fun decode(value: String): AgentMediaResult? = runCatching {
            codec.decodeFromString(serializer(), value)
        }.getOrNull()?.takeIf { it.status == "ok" && it.path.isNotBlank() }
    }
}

data class CachedSpeech(val path: String, val mediaType: String?, val cacheHit: Boolean)

internal object SpeechCacheKey {
    fun build(
        providerId: Long,
        providerBaseUrl: String,
        providerExtraJson: String,
        modelId: Long,
        modelName: String,
        modelExtraJson: String,
        text: String,
        voiceId: String?,
        speed: Float?,
        volume: Float?,
        pitch: Int?,
        format: String?,
        emotion: String?,
        instruction: String?
    ): String = MessageDigest.getInstance("SHA-256")
        .digest(
            listOf(
                providerId,
                providerBaseUrl,
                providerExtraJson,
                modelId,
                modelName,
                modelExtraJson,
                text,
                voiceId.orEmpty(),
                speed,
                volume,
                pitch,
                format.orEmpty(),
                emotion.orEmpty(),
                instruction.orEmpty()
            ).joinToString("\u0000").toByteArray()
        )
        .joinToString("") { "%02x".format(it) }
}

