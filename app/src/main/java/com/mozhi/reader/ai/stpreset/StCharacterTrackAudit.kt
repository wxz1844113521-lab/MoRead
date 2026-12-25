package com.mozhi.reader.ai.stpreset

import com.mozhi.reader.ai.media.ImageEvidenceKind
import com.mozhi.reader.ai.media.ImageEvidenceStatus
import com.mozhi.reader.ai.media.ImageGenerationEvidence

/** Character-track audit record produced during ST prompt freezing. */
data class CharacterTrackAudit(
    val warnings: List<String>,
    val evidence: List<ImageGenerationEvidence>
)

/**
 * Evaluates whether `<char>` character slots stayed on the native character track or were flattened
 * into the base prompt. Preserved slots keep `characterPrompts` + `characterCenters` + per-slot UC;
 * flattened slots produce an explicit `characterTrackSupported=false` warning for audit/UI surfaces.
 */
object StCharacterTrackAudit {
    fun evaluate(
        hadCharacterBlocks: Boolean,
        perCharacterPrompt: Boolean,
        keptCharacterCount: Int,
        existingWarnings: List<String> = emptyList()
    ): CharacterTrackAudit {
        val flattened = hadCharacterBlocks && !perCharacterPrompt
        val emptyOnSupportedTrack = hadCharacterBlocks && perCharacterPrompt && keptCharacterCount == 0
        val trackWarning = when {
            flattened ->
                "warning: 角色分栏被拍平合并进主提示词（characterTrackSupported=false，当前通道 perCharacterPrompt=false），" +
                    "未按原生 characterPrompts / characterCenters 发送，多角色特征可能互相串色。"
            emptyOnSupportedTrack ->
                "warning: perCharacterPrompt=true 但角色分栏为空，已回退为合并提示词。"
            else -> null
        }
        val warnings = (existingWarnings + listOfNotNull(trackWarning)).distinct()
        val evidence = buildList {
            add(
                ImageGenerationEvidence(
                    kind = ImageEvidenceKind.Character,
                    source = "characterTrackSupported",
                    value = perCharacterPrompt.toString(),
                    status = if (flattened || emptyOnSupportedTrack) ImageEvidenceStatus.Skipped else ImageEvidenceStatus.Applied,
                    reason = trackWarning ?: "characterTrackSupported=$perCharacterPrompt（原生分栏保留）"
                )
            )
            warnings.forEach { warning ->
                add(
                    ImageGenerationEvidence(
                        kind = ImageEvidenceKind.Character,
                        source = "stFreezeWarning",
                        value = "warning",
                        status = ImageEvidenceStatus.Unknown,
                        reason = warning
                    )
                )
            }
        }
        return CharacterTrackAudit(warnings, evidence)
    }
}
