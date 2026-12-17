package com.mozhi.reader.core.media

import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class AdoptedIllustrationAlbumItem(
    val id: String,
    val displayName: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val charOffset: Int,
    val imageFile: File,
    val mediaType: String,
    val adoptedAt: Long
)

class IllustrationAlbumSelection private constructor(items: List<AdoptedIllustrationAlbumItem>) {
    val items: List<AdoptedIllustrationAlbumItem> = items.toList()

    fun filterChapters(chapterIndexes: Set<Int>): IllustrationAlbumSelection =
        IllustrationAlbumSelection(items.filter { it.chapterIndex in chapterIndexes })

    fun reorder(ids: List<String>): IllustrationAlbumSelection {
        require(ids.size == items.size && ids.toSet().size == ids.size && ids.toSet() == items.map { it.id }.toSet()) {
            "排序必须恰好包含清单中的每张插图一次"
        }
        val byId = items.associateBy { it.id }
        return IllustrationAlbumSelection(ids.map { requireNotNull(byId[it]) })
    }

    companion object {
        fun fromAdopted(items: List<AdoptedIllustrationAlbumItem>): IllustrationAlbumSelection {
            require(items.map { it.id }.distinct().size == items.size) { "正式插图 ID 不能重复" }
            return IllustrationAlbumSelection(items)
        }
    }
}

object IllustrationAlbumExporter {
    fun export(
        selection: IllustrationAlbumSelection,
        bookTitle: String,
        outputFile: File
    ): File {
        require(selection.items.isNotEmpty()) { "没有可导出的正式插图" }
        require(bookTitle.isNotBlank()) { "书名不能为空" }
        val entries = selection.items.mapIndexed { index, item ->
            validate(item)
            val extension = item.mediaType.extension()
            val filename = "images/${(index + 1).toString().padStart(3, '0')}-${safeSlug(item.displayName)}.$extension"
            filename to item
        }
        outputFile.parentFile?.mkdirs()
        try {
            ZipOutputStream(outputFile.outputStream().buffered()).use { zip ->
                entries.forEach { (path, item) -> zip.writeFile(path, item.imageFile) }
                zip.putNextEntry(ZipEntry("metadata.csv"))
                zip.write(metadataCsv(bookTitle, entries).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        } catch (error: Throwable) {
            outputFile.delete()
            throw error
        }
        return outputFile
    }

    private fun validate(item: AdoptedIllustrationAlbumItem) {
        require(item.id.isNotBlank()) { "正式插图缺少 ID" }
        require(item.mediaType in setOf("image/png", "image/jpeg")) { "画册导出暂只支持 PNG 和 JPEG" }
        require(item.imageFile.isFile && item.imageFile.length() > 0L) { "正式插图文件不存在或为空" }
        require(item.chapterIndex >= 0 && item.charOffset >= 0) { "正式插图章节位置无效" }
    }

    private fun ZipOutputStream.writeFile(path: String, file: File) {
        putNextEntry(ZipEntry(path))
        file.inputStream().buffered().use { it.copyTo(this) }
        closeEntry()
    }

    private fun metadataCsv(bookTitle: String, entries: List<Pair<String, AdoptedIllustrationAlbumItem>>): String = buildString {
        appendLine("book_title,order,id,display_name,chapter_index,chapter_title,char_offset,filename,media_type,adopted_at")
        entries.forEachIndexed { index, (filename, item) ->
            appendLine(listOf(bookTitle, (index + 1).toString(), item.id, item.displayName,
                item.chapterIndex.toString(), item.chapterTitle, item.charOffset.toString(), filename,
                item.mediaType, item.adoptedAt.toString()).joinToString(",") { it.csvField() })
        }
    }

    private fun String.csvField(): String = "\"${replace("\"", "\"\"")}\""

    private fun safeSlug(value: String): String = value
        .lowercase()
        .replace(Regex("[^a-z0-9]+"), "-")
        .trim('-')
        .take(48)
        .trim('-')
        .ifBlank { "illustration" }

    private fun String.extension(): String = when (this) {
        "image/png" -> "png"
        "image/jpeg" -> "jpg"
        else -> error("Unsupported album image type")
    }
}
