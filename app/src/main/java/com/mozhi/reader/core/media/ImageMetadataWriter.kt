package com.mozhi.reader.core.media

import java.io.ByteArrayOutputStream

/**
 * 把生成参数写进图片二进制，遵循 A1111 / ComfyUI 社区格式：
 * - PNG：在 IEND 前插入 `tEXt`（纯 ASCII）或 `iTXt`（含中文）块，关键字 `parameters`；
 * - WebP：追加 RIFF `EXIF` 块，参数放在 ExifIFD 的 `UserComment`；
 * - JPEG：在 SOI 后插入 `APP1 Exif`，参数同样放在 `UserComment`。
 *
 * 若原图已带同类元数据则原样返回，不覆盖服务商自带的参数块。
 */
object ImageMetadataWriter {
    private val pngSignature = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )

    fun write(bytes: ByteArray, parameters: String): ByteArray {
        if (parameters.isBlank()) return bytes
        return when (ImageStorageTranscoder.detectMime(bytes)) {
            "image/png" -> writePng(bytes, parameters)
            "image/webp" -> writeWebp(bytes, parameters)
            "image/jpeg" -> writeJpeg(bytes, parameters)
            else -> bytes
        }
    }

    /** 读取 PNG 的 `parameters` 文本块；测试与导出校验共用。 */
    fun readPngParameters(bytes: ByteArray): String? {
        if (!isPng(bytes)) return null
        var offset = 8
        while (offset + 12 <= bytes.size) {
            val length = readU32(bytes, offset)
            if (length < 0 || offset + 12L + length > bytes.size) return null
            val type = String(bytes, offset + 4, 4, Charsets.US_ASCII)
            val dataStart = offset + 8
            if (type == "tEXt" || type == "iTXt") {
                val text = parseTextChunk(bytes, dataStart, length, type == "iTXt")
                if (text?.first.equals("parameters", ignoreCase = true)) return text?.second
            }
            if (type == "IEND") return null
            offset = dataStart + length + 4
        }
        return null
    }

    private fun parseTextChunk(bytes: ByteArray, start: Int, length: Int, itxt: Boolean): Pair<String, String>? {
        val end = start + length
        var keywordEnd = start
        while (keywordEnd < end && bytes[keywordEnd] != 0.toByte()) keywordEnd++
        if (keywordEnd >= end) return null
        val keyword = String(bytes, start, keywordEnd - start, Charsets.ISO_8859_1)
        if (!itxt) {
            return keyword to String(bytes, keywordEnd + 1, end - keywordEnd - 1, Charsets.ISO_8859_1)
        }
        if (keywordEnd + 3 > end) return null
        var cursor = keywordEnd + 3
        val languageEnd = indexOfZero(bytes, cursor, end) ?: return null
        cursor = languageEnd + 1
        val translatedEnd = indexOfZero(bytes, cursor, end) ?: return null
        cursor = translatedEnd + 1
        return keyword to String(bytes, cursor, end - cursor, Charsets.UTF_8)
    }

    private fun writePng(bytes: ByteArray, parameters: String): ByteArray {
        if (readPngParameters(bytes) != null) return bytes
        val chunk = buildTextChunk(parameters)
        val iend = findChunk(bytes, "IEND") ?: return bytes
        val output = ByteArray(bytes.size + chunk.size)
        System.arraycopy(bytes, 0, output, 0, iend)
        System.arraycopy(chunk, 0, output, iend, chunk.size)
        System.arraycopy(bytes, iend, output, iend + chunk.size, bytes.size - iend)
        return output
    }

    private fun buildTextChunk(text: String): ByteArray {
        val keyword = "parameters".toByteArray(Charsets.ISO_8859_1)
        val ascii = text.all { it.code in 0x20..0x7E || it == '\n' || it == '\t' }
        val body: ByteArray
        val type: String
        if (ascii) {
            val content = text.toByteArray(Charsets.ISO_8859_1)
            body = ByteArray(keyword.size + 1 + content.size)
            System.arraycopy(keyword, 0, body, 0, keyword.size)
            body[keyword.size] = 0
            System.arraycopy(content, 0, body, keyword.size + 1, content.size)
            type = "tEXt"
        } else {
            val content = text.toByteArray(Charsets.UTF_8)
            body = ByteArray(keyword.size + 5 + content.size)
            System.arraycopy(keyword, 0, body, 0, keyword.size)
            body[keyword.size] = 0
            body[keyword.size + 1] = 0
            body[keyword.size + 2] = 0
            body[keyword.size + 3] = 0
            body[keyword.size + 4] = 0
            System.arraycopy(content, 0, body, keyword.size + 5, content.size)
            type = "iTXt"
        }
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        val chunk = ByteArray(12 + body.size)
        writeU32(chunk, 0, body.size)
        System.arraycopy(typeBytes, 0, chunk, 4, 4)
        System.arraycopy(body, 0, chunk, 8, body.size)
        var crc = crc32(typeBytes, 0xFFFFFFFF.toInt())
        crc = crc32(body, crc)
        writeU32(chunk, 8 + body.size, crc xor 0xFFFFFFFF.toInt())
        return chunk
    }

    private fun writeWebp(bytes: ByteArray, parameters: String): ByteArray {
        if (hasRiffChunk(bytes, "EXIF")) return bytes
        val tiff = buildTiff(parameters) ?: return bytes
        val chunks = ArrayList<ByteArray>()
        var hasVp8x = false
        var vp8Size: Triple<Int, Int, Boolean>? = null
        var offset = 12
        while (offset + 8 <= bytes.size) {
            val fourcc = String(bytes, offset, 4, Charsets.US_ASCII)
            val size = readU32LE(bytes, offset + 4)
            if (size < 0 || offset + 8L + size > bytes.size) return bytes
            val padded = size + (size and 1)
            val end = minOf(offset + 8 + padded, bytes.size)
            val chunkBytes = if (end == offset + 8 + padded) {
                bytes.copyOfRange(offset, end)
            } else {
                bytes.copyOfRange(offset, end) + ByteArray((offset + 8 + padded) - end)
            }
            when (fourcc) {
                "VP8X" -> {
                    if (chunkBytes.size < 18) return bytes
                    hasVp8x = true
                    chunkBytes[8] = (chunkBytes[8].toInt() or 0x08).toByte()
                    chunks += chunkBytes
                }
                "EXIF" -> Unit
                else -> {
                    if (vp8Size == null && (fourcc == "VP8 " || fourcc == "VP8L")) {
                        vp8Size = parseWebpFrameInfo(fourcc, chunkBytes, 8, size)
                    }
                    chunks += chunkBytes
                }
            }
            offset += 8 + padded
        }
        if (chunks.isEmpty()) return bytes
        if (!hasVp8x) {
            val info = vp8Size ?: return bytes
            val (width, height, hasAlpha) = info
            if (width !in 1..0x1000000 || height !in 1..0x1000000) return bytes
            val vp8xPayload = ByteArray(10)
            vp8xPayload[0] = (0x08 or (if (hasAlpha) 0x10 else 0)).toByte()
            val wMinus1 = width - 1
            val hMinus1 = height - 1
            vp8xPayload[4] = (wMinus1 and 0xFF).toByte()
            vp8xPayload[5] = ((wMinus1 ushr 8) and 0xFF).toByte()
            vp8xPayload[6] = ((wMinus1 ushr 16) and 0xFF).toByte()
            vp8xPayload[7] = (hMinus1 and 0xFF).toByte()
            vp8xPayload[8] = ((hMinus1 ushr 8) and 0xFF).toByte()
            vp8xPayload[9] = ((hMinus1 ushr 16) and 0xFF).toByte()
            chunks.add(0, riffChunk("VP8X", vp8xPayload))
        }
        val exif = riffChunk("EXIF", tiff)
        val payloadSize = chunks.sumOf { it.size } + exif.size
        val output = ByteArrayOutputStream(payloadSize + 12)
        output.write("RIFF".toByteArray(Charsets.US_ASCII))
        writeU32LETo(output, 4 + payloadSize)
        output.write("WEBP".toByteArray(Charsets.US_ASCII))
        chunks.forEach(output::write)
        output.write(exif)
        return output.toByteArray()
    }

    /** Parses (width, height, hasAlpha) from a VP8 or VP8L bitstream chunk; null if malformed. */
    private fun parseWebpFrameInfo(fourcc: String, chunk: ByteArray, start: Int, size: Int): Triple<Int, Int, Boolean>? {
        if (fourcc == "VP8 ") {
            if (size < 10 || start + 10 > chunk.size) return null
            if ((chunk[start].toInt() and 0x01) != 0) return null // not a keyframe
            val s0 = chunk[start + 3].toInt() and 0xFF
            val s1 = chunk[start + 4].toInt() and 0xFF
            val s2 = chunk[start + 5].toInt() and 0xFF
            if (s0 != 0x9D || s1 != 0x01 || s2 != 0x2A) return null
            val width = ((chunk[start + 6].toInt() and 0xFF) or ((chunk[start + 7].toInt() and 0xFF) shl 8)) and 0x3FFF
            val height = ((chunk[start + 8].toInt() and 0xFF) or ((chunk[start + 9].toInt() and 0xFF) shl 8)) and 0x3FFF
            return if (width > 0 && height > 0) Triple(width, height, false) else null
        }
        if (fourcc == "VP8L") {
            if (size < 5 || start + 5 > chunk.size) return null
            if ((chunk[start].toInt() and 0xFF) != 0x2F) return null
            val bits = readU32LE(chunk, start + 1)
            val width = (bits and 0x3FFF) + 1
            val height = ((bits ushr 14) and 0x3FFF) + 1
            val hasAlpha = ((bits ushr 28) and 1) != 0
            return if (width > 0 && height > 0) Triple(width, height, hasAlpha) else null
        }
        return null
    }

    private fun writeJpeg(bytes: ByteArray, parameters: String): ByteArray {
        if (hasJpegExif(bytes)) return bytes
        val tiff = buildTiff(parameters) ?: return bytes
        val prefix = byteArrayOf(
            0xFF.toByte(), 0xE1.toByte(),
            (((tiff.size + 8) ushr 8) and 0xFF).toByte(),
            ((tiff.size + 8) and 0xFF).toByte()
        )
        val marker = "Exif".toByteArray(Charsets.US_ASCII) + byteArrayOf(0, 0)
        if (tiff.size + 8 > 0xFFFF) return bytes
        val output = ByteArray(2 + prefix.size + marker.size + tiff.size + bytes.size - 2)
        var cursor = 0
        System.arraycopy(bytes, 0, output, 0, 2)
        cursor += 2
        System.arraycopy(prefix, 0, output, cursor, prefix.size)
        cursor += prefix.size
        System.arraycopy(marker, 0, output, cursor, marker.size)
        cursor += marker.size
        System.arraycopy(tiff, 0, output, cursor, tiff.size)
        cursor += tiff.size
        System.arraycopy(bytes, 2, output, cursor, bytes.size - 2)
        return output
    }

    /** Little-endian TIFF: IFD0 points to ExifIFD containing UserComment (0x9286). */
    private fun buildTiff(comment: String): ByteArray? {
        val ascii = comment.all { it.code in 0x20..0x7E || it == '\n' || it == '\t' }
        val header = if (ascii) "ASCII".toByteArray(Charsets.US_ASCII) + byteArrayOf(0, 0, 0)
        else "UNICODE".toByteArray(Charsets.US_ASCII) + byteArrayOf(0)
        val payload = if (ascii) comment.toByteArray(Charsets.ISO_8859_1)
        else comment.toByteArray(Charsets.UTF_16LE)
        val userComment = header + payload
        val ifd0Size = 2 + 12 + 4
        val exifIfdOffset = 8 + ifd0Size
        val exifIfdSize = 2 + 12 + 4
        val valueOffset = exifIfdOffset + exifIfdSize
        val total = valueOffset + userComment.size
        if (total > 60_000) return null
        val out = ByteArray(total)
        out[0] = 0x49
        out[1] = 0x49
        writeU16LE(out, 2, 42)
        writeU32LE(out, 4, 8)
        writeU16LE(out, 8, 1)
        writeU16LE(out, 10, 0x8769)
        writeU16LE(out, 12, 4)
        writeU32LE(out, 14, 1)
        writeU32LE(out, 18, exifIfdOffset)
        writeU32LE(out, 22, 0)
        writeU16LE(out, exifIfdOffset, 1)
        writeU16LE(out, exifIfdOffset + 2, 0x9286)
        writeU16LE(out, exifIfdOffset + 4, 7)
        writeU32LE(out, exifIfdOffset + 6, userComment.size)
        writeU32LE(out, exifIfdOffset + 10, valueOffset)
        writeU32LE(out, exifIfdOffset + 14, 0)
        System.arraycopy(userComment, 0, out, valueOffset, userComment.size)
        return out
    }

    private fun hasJpegExif(bytes: ByteArray): Boolean {
        var pos = 2
        while (pos + 4 <= bytes.size) {
            if (bytes[pos] != 0xFF.toByte()) break
            val marker = bytes[pos + 1].toInt() and 0xFF
            if (marker == 0xDA || marker == 0xD9) break
            if (marker == 0x00 || marker == 0x01 || marker in 0xD0..0xD8) {
                pos += 2
                continue
            }
            val length = ((bytes[pos + 2].toInt() and 0xFF) shl 8) or (bytes[pos + 3].toInt() and 0xFF)
            if (length < 2 || pos + 2 + length > bytes.size) break
            if (marker == 0xE1 && pos + 10 <= bytes.size &&
                bytes[pos + 4] == 0x45.toByte() && bytes[pos + 5] == 0x78.toByte() &&
                bytes[pos + 6] == 0x69.toByte() && bytes[pos + 7] == 0x66.toByte()) {
                return true
            }
            pos += 2 + length
        }
        return false
    }

    private fun hasRiffChunk(bytes: ByteArray, name: String): Boolean {
        var offset = 12
        while (offset + 8 <= bytes.size) {
            val fourcc = String(bytes, offset, 4, Charsets.US_ASCII)
            val size = readU32LE(bytes, offset + 4)
            if (size < 0 || offset + 8L + size > bytes.size) return false
            if (fourcc == name) return true
            offset += 8 + size + (size and 1)
        }
        return false
    }

    private fun riffChunk(name: String, payload: ByteArray): ByteArray {
        val pad = payload.size and 1
        val out = ByteArray(8 + payload.size + pad)
        System.arraycopy(name.toByteArray(Charsets.US_ASCII), 0, out, 0, 4)
        writeU32LE(out, 4, payload.size)
        System.arraycopy(payload, 0, out, 8, payload.size)
        return out
    }

    private fun findChunk(bytes: ByteArray, name: String): Int? {
        var offset = 8
        while (offset + 12 <= bytes.size) {
            val length = readU32(bytes, offset)
            if (length < 0 || offset + 12L + length > bytes.size) return null
            if (String(bytes, offset + 4, 4, Charsets.US_ASCII) == name) return offset
            offset += 12 + length
        }
        return null
    }

    private fun isPng(bytes: ByteArray): Boolean =
        bytes.size >= 8 && pngSignature.indices.all { bytes[it] == pngSignature[it] }

    private fun indexOfZero(bytes: ByteArray, from: Int, end: Int): Int? {
        for (index in from until end) if (bytes[index] == 0.toByte()) return index
        return null
    }

    private fun readU32(bytes: ByteArray, offset: Int): Int {
        if (offset + 4 > bytes.size) return -1
        return ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
    }

    private fun readU32LE(bytes: ByteArray, offset: Int): Int {
        if (offset + 4 > bytes.size) return -1
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }

    private fun writeU32(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value ushr 24).toByte()
        bytes[offset + 1] = (value ushr 16).toByte()
        bytes[offset + 2] = (value ushr 8).toByte()
        bytes[offset + 3] = value.toByte()
    }

    private fun writeU32LE(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value and 0xFF).toByte()
        bytes[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        bytes[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        bytes[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    private fun writeU32LETo(output: ByteArrayOutputStream, value: Int) {
        output.write(value and 0xFF)
        output.write((value ushr 8) and 0xFF)
        output.write((value ushr 16) and 0xFF)
        output.write((value ushr 24) and 0xFF)
    }

    private fun writeU16LE(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value and 0xFF).toByte()
        bytes[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    }

    private val crcTable = IntArray(256).also { table ->
        for (index in 0 until 256) {
            var value = index
            repeat(8) {
                value = if (value and 1 != 0) 0xEDB88320.toInt() xor (value ushr 1) else value ushr 1
            }
            table[index] = value
        }
    }

    private fun crc32(bytes: ByteArray, initial: Int): Int {
        var crc = initial
        for (byte in bytes) {
            crc = crcTable[(crc xor byte.toInt()) and 0xFF] xor (crc ushr 8)
        }
        return crc
    }
}
