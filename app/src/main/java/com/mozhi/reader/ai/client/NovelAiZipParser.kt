package com.mozhi.reader.ai.client

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/** NovelAI 响应解包：ZIP 取最后一张终图，裸图片直通，二进制流提取最后一张完整 PNG。 */
internal object NovelAiZipParser {
    private const val MAX_ENTRY_BYTES = 30 * 1024 * 1024
    private val IMAGE_SUFFIXES = listOf(".png", ".jpg", ".jpeg", ".webp")
    private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val JPEG_SIGNATURE = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())

    /** Backwards-compatible alias used by older call sites and tests: last image entry in the zip. */
    fun firstImage(bytes: ByteArray): ByteArray? {
        if (bytes.isEmpty()) return null
        if (!isZip(bytes)) return null
        return extractZipImage(bytes)
    }

    fun extractImage(bytes: ByteArray): ByteArray? {
        if (bytes.isEmpty() || bytes.size > MAX_ENTRY_BYTES) return null
        if (isZip(bytes)) return extractZipImage(bytes)
        if (isRawImage(bytes)) return bytes.copyOf()
        return extractLastEmbeddedPng(bytes)
    }

    private fun extractZipImage(bytes: ByteArray): ByteArray? {
        var last: ByteArray? = null
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && IMAGE_SUFFIXES.any(entry.name.lowercase()::endsWith)) {
                        val data = readLimited(zip)
                        if (data.isNotEmpty()) last = data
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        } catch (error: IllegalArgumentException) {
            throw error
        } catch (_: Exception) {
            return last
        }
        return last
    }

    private fun isZip(bytes: ByteArray): Boolean =
        bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
            (bytes[2] == 0x03.toByte() || bytes[2] == 0x05.toByte())

    private fun isRawImage(bytes: ByteArray): Boolean =
        bytes.startsWith(PNG_SIGNATURE) || bytes.startsWith(JPEG_SIGNATURE) ||
            (bytes.size >= 12 && bytes.startsWith("RIFF".toByteArray(Charsets.US_ASCII)) &&
                String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP")

    private fun extractLastEmbeddedPng(bytes: ByteArray): ByteArray? {
        var last: ByteArray? = null
        var searchFrom = 0
        while (searchFrom <= bytes.size - PNG_SIGNATURE.size) {
            val start = indexOf(bytes, PNG_SIGNATURE, searchFrom)
            if (start < 0) break
            val end = completePngEnd(bytes, start)
            if (end != null) {
                last = bytes.copyOfRange(start, end)
                searchFrom = end
            } else {
                searchFrom = start + 1
            }
        }
        return last
    }

    /** Walks PNG chunks from [start] and returns the exclusive end after IEND, or null if truncated. */
    private fun completePngEnd(bytes: ByteArray, start: Int): Int? {
        var offset = start + PNG_SIGNATURE.size
        while (offset + 12 <= bytes.size) {
            val length = ((bytes[offset].toInt() and 0xFF) shl 24) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
                (bytes[offset + 3].toInt() and 0xFF)
            if (length < 0 || length > MAX_ENTRY_BYTES) return null
            val chunkType = offset + 4
            val chunkEnd = offset.toLong() + 12L + length
            if (chunkEnd > bytes.size) return null
            val type = String(bytes, chunkType, 4, Charsets.US_ASCII)
            if (type == "IEND") return chunkEnd.toInt()
            offset = chunkEnd.toInt()
        }
        return null
    }

    private fun indexOf(bytes: ByteArray, pattern: ByteArray, from: Int): Int {
        var i = from.coerceAtLeast(0)
        val lastStart = bytes.size - pattern.size
        while (i <= lastStart) {
            var matched = true
            for (j in pattern.indices) {
                if (bytes[i + j] != pattern[j]) {
                    matched = false
                    break
                }
            }
            if (matched) return i
            i++
        }
        return -1
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean {
        if (size < prefix.size) return false
        for (i in prefix.indices) if (this[i] != prefix[i]) return false
        return true
    }

    private fun readLimited(input: ZipInputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            require(total <= MAX_ENTRY_BYTES) { "生成图片超过 30 MB，已取消保存" }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }
}