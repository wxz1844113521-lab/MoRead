package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.audiobook.ActiveVoiceDeliveryPrefs
import com.mozhi.reader.ai.audiobook.InlineVoiceEvent
import com.mozhi.reader.ai.audiobook.InlineVoiceEventCodec
import com.mozhi.reader.ai.audiobook.PerformanceDirector
import com.mozhi.reader.ai.audiobook.TtsDeliverySanitizer
import java.util.Locale

internal data class MiniMaxSpeechPerformance(
    val speedMultiplier: Float = 1f,
    val volumeMultiplier: Float = 1f,
    val pitchOffset: Int = 0,
    val pauseSeconds: Float? = null,
    val inlineEvents: List<InlineVoiceEvent> = emptyList(),
    val bannedTags: Set<String> = emptySet()
) {
    fun applyToText(text: String, supportsInlineEvents: Boolean = false): String {
        var processed = PerformanceDirector.sanitizeSpokenText(text)
        if (supportsInlineEvents && inlineEvents.isNotEmpty()) {
            processed = InlineVoiceEventCodec.applyInlineEvents(processed, inlineEvents) { event ->
                val mapped = TtsDeliverySanitizer.toMiniMax28Event(event.tag)
                    ?: return@applyInlineEvents null
                if (TtsDeliverySanitizer.isTagBanned(mapped, bannedTags)) return@applyInlineEvents null
                "($mapped)"
            }
        }
        val pause = pauseSeconds ?: return processed
        if ("<#" in processed) return processed
        val marker = "<#${String.format(Locale.ROOT, "%.2f", pause)}#>"
        val lastContent = processed.indexOfLast { !it.isWhitespace() }
        if (lastContent < 0) return processed
        return if (processed[lastContent] in TRAILING_QUOTES) {
            processed.substring(0, lastContent) + marker + processed.substring(lastContent)
        } else {
            processed.substring(0, lastContent + 1) + marker + processed.substring(lastContent + 1)
        }
    }

    companion object {
        private val TRAILING_QUOTES = setOf('”', '’', '」', '』', '"', '\'')

        /** Only MiniMax 2.8 models accept inline `(chuckle)` / `(sigh)` interjection tags reliably. */
        fun supportsInlineEvents(modelName: String): Boolean =
            modelName.contains("2.8", ignoreCase = true)
    }
}

internal object MiniMaxSpeechPerformanceMapper {
    fun map(
        emotion: String?,
        instruction: String?,
        bannedTags: Set<String> = ActiveVoiceDeliveryPrefs.bannedTags()
    ): MiniMaxSpeechPerformance {
        val style = PerformanceDirector.decodeStyle(instruction)
        val allowedEmotion = TtsDeliverySanitizer.filterTone(emotion, bannedTags)
        val inlineEvents = PerformanceDirector.decodeEvents(instruction, bannedTags)
        var speed = 1f
        var volume = 1f
        var pitch = 0

        when (allowedEmotion) {
            "开心" -> { speed *= 1.04f; volume *= 1.03f; pitch += 1 }
            "悲伤" -> { speed *= 0.90f; volume *= 0.92f; pitch -= 1 }
            "愤怒" -> { speed *= 1.06f; volume *= 1.12f; pitch += 1 }
            "恐惧" -> { speed *= 0.96f; volume *= 0.94f; pitch += 1 }
            "厌恶" -> { speed *= 0.94f; volume *= 0.96f; pitch -= 1 }
            "惊讶" -> { speed *= 1.08f; volume *= 1.05f; pitch += 2 }
        }

        val rawCue = PerformanceDirector.stripStylePrefix(instruction)
        val cue = if (rawCue.isNotBlank() && !TtsDeliverySanitizer.isTagBanned(rawCue, bannedTags)) rawCue else ""
        if (cue.containsAny("轻声", "低声", "耳语", "呢喃", "柔和", "气声")) {
            speed *= 0.94f
            volume *= 0.82f
            pitch -= 1
        }
        if (cue.containsAny("激动", "高声", "大喊", "喊叫", "怒吼", "高涨", "有力")) {
            speed *= 1.05f
            volume *= 1.16f
            pitch += 1
        }
        if (cue.containsAny("急促", "快速", "语速加快", "紧张")) speed *= 1.12f
        if (cue.containsAny("缓慢", "慢顿", "放慢", "迟疑", "犹豫", "哽咽")) speed *= 0.89f
        if (cue.containsAny("平静", "克制", "冷静", "淡然")) {
            speed = 1f + (speed - 1f) * 0.4f
            volume = 1f + (volume - 1f) * 0.4f
        }
        if (cue.containsAny("颤抖", "发颤")) {
            speed *= 0.94f
            volume *= 0.94f
            pitch += 1
        }
        val rawPause = when {
            cue.containsAny("长停", "长时间停顿", "沉默片刻", "良久") -> 0.55f
            cue.containsAny("句末短停", "稍停", "短停", "停顿", "半拍", "留白", "慢顿") -> 0.28f
            else -> null
        }

        val scaledSpeed = PerformanceDirector.scaleMiniMaxDelta(speed, style)
        val scaledVolume = PerformanceDirector.scaleMiniMaxDelta(volume, style)
        val scaledPitch = if (style == com.mozhi.reader.core.speech.NarrationStyle.THEATER) {
            (pitch * 1.4f).toInt()
        } else {
            pitch
        }

        return MiniMaxSpeechPerformance(
            speedMultiplier = scaledSpeed.coerceIn(0.75f, 1.25f),
            volumeMultiplier = scaledVolume.coerceIn(0.70f, 1.32f),
            pitchOffset = scaledPitch.coerceIn(-4, 4),
            pauseSeconds = PerformanceDirector.scaleMiniMaxPause(rawPause, style),
            inlineEvents = inlineEvents,
            bannedTags = bannedTags
        )
    }
}

private fun String.containsAny(vararg values: String): Boolean = values.any(::contains)
