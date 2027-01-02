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
        instruction: String?,
        deliverySignature: String = deliverySignatureFor(providerBaseUrl, modelName)
    ): String {
        val parts = buildList {
            add(providerId)
            add(providerBaseUrl)
            add(providerExtraJson)
            add(modelId)
            add(modelName)
            add(modelExtraJson)
            add(text)
            add(voiceId.orEmpty())
            add(speed)
            add(volume)
            add(pitch)
            add(format.orEmpty())
            add(emotion.orEmpty())
            add(instruction.orEmpty())
            if (deliverySignature.isNotEmpty()) add(deliverySignature)
        }
        return MessageDigest.getInstance("SHA-256")
            .digest(parts.joinToString("\u0000").toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    fun deliverySignatureFor(providerBaseUrl: String, modelName: String): String {
        val lower = modelName.trim().lowercase().substringAfterLast('/')
        val isFish = providerBaseUrl.contains("fish.audio", ignoreCase = true) ||
            lower.startsWith("drama-3") || lower.startsWith("s3") || lower.startsWith("s2") ||
            lower == "s1" || lower.startsWith("fish-speech")
        return com.mozhi.reader.ai.audiobook.ActiveVoiceDeliveryPrefs.cacheSignature(isFish)
    }

    fun audioExtension(mediaType: String?, requested: String?): String = when {
        mediaType?.contains("ogg", true) == true || mediaType?.contains("opus", true) == true -> "ogg"
        mediaType?.contains("wav", true) == true || requested == "wav" -> "wav"
        mediaType?.contains("flac", true) == true || requested == "flac" -> "flac"
        mediaType?.contains("aac", true) == true || requested == "aac" -> "aac"
        else -> "mp3"
    }

    fun mediaTypeForExtension(extension: String): String = when (extension.lowercase()) {
        "ogg", "opus" -> "audio/ogg"
        "wav" -> "audio/wav"
        "flac" -> "audio/flac"
        "aac" -> "audio/aac"
        else -> "audio/mpeg"
    }
}

