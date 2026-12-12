package com.mozhi.reader.ai.client

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/** NovelAI zip 响应解包：取第一张图片文件，读取时限流防 zip 炸弹。 */
internal object NovelAiZipParser {
    private const val MAX_ENTRY_BYTES = 30 * 1024 * 1024
    private val IMAGE_SUFFIXES = listOf(".png", ".jpg", ".jpeg", ".webp")

    fun firstImage(bytes: ByteArray): ByteArray? {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && IMAGE_SUFFIXES.any(entry.name.lowercase()::endsWith)) {
                    return readLimited(zip)
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return null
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
