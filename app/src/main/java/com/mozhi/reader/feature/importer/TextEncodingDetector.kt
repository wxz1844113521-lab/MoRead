package com.mozhi.reader.feature.importer

import java.nio.ByteBuffer
import java.io.File
import java.io.InputStreamReader
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import javax.inject.Inject
import org.mozilla.universalchardet.UniversalDetector

class TextEncodingDetector @Inject constructor() {
    /** Validate/decode in bounded chunks. An invalid encoding retries from disk, not from an in-memory copy. */
    fun decodeToFile(source: File, target: File, checkActive: () -> Unit = {},
        onProgress: (Long, Long) -> Unit = { _, _ -> }): String {
        var bomDetected = false
        val detected = source.inputStream().use { input ->
            val bytes = ByteArray(64 * 1024)
            val detector = UniversalDetector(null)
            var first = true
            while (!detector.isDone) {
                checkActive()
                val read = input.read(bytes)
                if (read < 0) break
                if (first) {
                    first = false
                    detectBom(bytes.copyOf(minOf(read, 3)))?.let {
                        bomDetected = true
                        return@use it
                    }
                }
                detector.handleData(bytes, 0, read)
            }
            detector.dataEnd()
            detector.detectedCharset
        }
        val primary = runCatching { Charset.forName(detected ?: "UTF-8") }.getOrDefault(Charsets.UTF_8)
        val candidates = candidateCharsets(primary, hasBom = bomDetected)
        for (charset in candidates) {
            try {
                transcode(source, target, charset, strict = true, checkActive, onProgress)
                return charset.name()
            } catch (_: CharacterCodingException) {
                // Detection is heuristic; strictly validate the entire source, including its tail.
            }
        }
        transcode(source, target, primary, strict = false, checkActive, onProgress)
        return primary.name()
    }

    private fun transcode(source: File, target: File, charset: Charset, strict: Boolean,
        checkActive: () -> Unit, onProgress: (Long, Long) -> Unit) {
        val action = if (strict) CodingErrorAction.REPORT else CodingErrorAction.REPLACE
        val decoder = charset.newDecoder().onMalformedInput(action).onUnmappableCharacter(action)
        source.inputStream().use { input ->
            InputStreamReader(input, decoder).use { reader ->
                target.outputStream().buffered().writer(Charsets.UTF_16LE).use { writer ->
                    val buffer = CharArray(16 * 1024)
                    val normalized = CharArray(buffer.size)
                    var first = true
                    var previousCr = false
                    while (true) {
                        checkActive()
                        val count = reader.read(buffer)
                        if (count < 0) break
                        var written = 0
                        for (index in 0 until count) {
                            val char = buffer[index]
                            if (first) {
                                first = false
                                if (char == '\uFEFF') continue
                            }
                            if (char == '\n' && previousCr) { previousCr = false; continue }
                            normalized[written++] = if (char == '\r') '\n' else char
                            previousCr = char == '\r'
                        }
                        writer.write(normalized, 0, written)
                        onProgress(input.channel.position(), source.length())
                    }
                }
            }
        }
    }

    fun decode(bytes: ByteArray): DetectedText {
        val bomCharset = detectBom(bytes)
        val detected = bomCharset ?: detectWithUniversalDetector(bytes)
        val charset = runCatching { Charset.forName(detected ?: "UTF-8") }
            .getOrElse { Charsets.UTF_8 }

        val decoded = candidateCharsets(charset, hasBom = bomCharset != null)
            .firstNotNullOfOrNull { candidate ->
                decodeStrict(bytes, candidate)?.let { candidate to it }
            }
            ?: (charset to bytes.toString(charset))

        return DetectedText(
            charsetName = decoded.first.name(),
            text = decoded.second.removePrefix("\uFEFF")
                .replace("\r\n", "\n")
                .replace('\r', '\n')
        )
    }

    private fun detectWithUniversalDetector(bytes: ByteArray): String? {
        val detector = UniversalDetector(null)
        detector.handleData(bytes, 0, bytes.size)
        detector.dataEnd()
        return detector.detectedCharset.also { detector.reset() }
    }

    private fun detectBom(bytes: ByteArray): String? = when {
        bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte() -> "UTF-8"
        bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> "UTF-16LE"
        bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> "UTF-16BE"
        else -> null
    }

    private fun decodeStrict(bytes: ByteArray, charset: Charset): String? = try {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (_: CharacterCodingException) {
        null
    }

    private fun candidateCharsets(primary: Charset, hasBom: Boolean): List<Charset> {
        val defaults = fallbackCharsets(primary)
        if (!hasBom && primary.name().uppercase() in AMBIGUOUS_SINGLE_BYTE_CHARSETS) {
            val preferred = listOf("UTF-8", "GB18030")
                .mapNotNull { runCatching { Charset.forName(it) }.getOrNull() }
            return (preferred + primary + defaults).distinct()
        }
        return (listOf(primary) + defaults).distinct()
    }

    private fun fallbackCharsets(primary: Charset): List<Charset> =
        listOf("UTF-8", "GB18030", "Big5", "UTF-16LE", "UTF-16BE")
            .mapNotNull { runCatching { Charset.forName(it) }.getOrNull() }
            .filterNot { it == primary }

    private companion object {
        // juniversalchardet 常把短篇/混排 GBK/GB18030 中文误判为单字节编码；单字节严格解码几乎不会报错，需先试 UTF-8/GB18030。
        val AMBIGUOUS_SINGLE_BYTE_CHARSETS = setOf(
            "WINDOWS-1252", "ISO-8859-1", "WINDOWS-1251", "MACCYRILLIC",
            "KOI8-R", "IBM855", "IBM866", "ISO-8859-2", "ISO-8859-5", "ISO-8859-7"
        )
    }
}
