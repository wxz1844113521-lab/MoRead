package com.mozhi.reader.core.library

import android.content.Context
import android.graphics.BitmapFactory
import com.mozhi.reader.core.database.dao.IllustrationDao
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.datastore.ReaderSettingsRepository
import com.mozhi.reader.core.media.IllustrationThumbnailCache
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Singleton
class IllustrationRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: IllustrationDao,
    private val settingsRepository: ReaderSettingsRepository
) {
    fun observeForBook(bookId: Long): Flow<List<IllustrationEntity>> = dao.observeForBook(bookId)

    fun observeForReader(bookId: Long): Flow<List<IllustrationEntity>> = combine(dao.observeForBook(bookId), dao.observeUses(bookId)) { images, uses ->
        images.flatMap { image ->
            val related = uses.filter { it.illustrationId == image.id }
            if (related.isEmpty()) listOf(image) else related.filter { it.current && it.chapterIndex != null && it.purpose in setOf("INLINE", "CG") }
                .map { image.copy(chapterIndex = it.chapterIndex, charOffset = it.charOffset, textAnchorJson = it.anchorJson) }
        }.distinctBy { Triple(it.id, it.chapterIndex, it.charOffset) }
    }

    fun observeUses(bookId: Long) = dao.observeUses(bookId)

    suspend fun detachFromReader(image: IllustrationEntity) = dao.detachFromReader(image)

    suspend fun currentUses(imageId: Long) = dao.currentUses(imageId)

    suspend fun get(id: Long): IllustrationEntity? = dao.get(id)

    suspend fun switchReaderReference(previous: IllustrationEntity, existingAssetId: Long): IllustrationEntity {
        val target = dao.get(existingAssetId) ?: error("历史正式资产不存在。")
        require(target.bookId == previous.bookId)
        withContext(Dispatchers.IO) {
            require(File(target.imagePath).let { it.isFile && it.length() > 0 }) { "历史版本图片不存在。" }
        }
        val saved = dao.switchReaderReference(previous, existingAssetId)
        settingsRepository.setArtEmbedded(saved.bookId, true)
        return saved
    }

    /**
     * 同一正文锚点（bookId + chapterIndex + charOffset + anchorJson）下曾使用过的正式历史版本，
     * 按 createdAt 升序返回；包含当前版本，并过滤掉文件已丢失的资产。
     */
    suspend fun versionsForReaderAnchor(image: IllustrationEntity): List<IllustrationEntity> {
        val chapter = image.chapterIndex ?: return withContext(Dispatchers.IO) {
            listOf(image).filter { File(it.imagePath).let { file -> file.isFile && file.length() > 0 } }
        }
        val anchor = image.textAnchorJson
        val offset = image.charOffset
        val ids = linkedSetOf(image.id)
        if (offset != null) {
            dao.usesForReaderAnchor(image.bookId, chapter, offset, anchor)
                .filter { it.purpose in setOf("INLINE", "CG") }
                .mapTo(ids) { it.illustrationId }
        }
        val rows = ids.mapNotNull { id -> if (id == image.id) image else dao.get(id) }
            .filter { it.bookId == image.bookId && it.imagePath.isNotBlank() }
        return withContext(Dispatchers.IO) {
            rows.filter { File(it.imagePath).let { file -> file.isFile && file.length() > 0 } }
                .sortedWith(compareBy({ it.createdAt }, { it.id }))
        }
    }

    /** v13 之前选区生图只有文件没有元数据；首次进书籍详情时补进插图廊。 */
    suspend fun backfillLegacyFiles(bookId: Long) {
        val known = dao.getForBook(bookId).mapTo(hashSetOf()) { File(it.imagePath).canonicalPath }
        val directory = File(context.filesDir, "illustrations/$bookId")
        directory.listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in IMAGE_EXTENSIONS }
            ?.filterNot { it.canonicalPath in known }
            ?.forEach { file ->
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                dao.insert(
                    IllustrationEntity(
                        bookId = bookId,
                        prompt = "旧版本生成的书籍插图",
                        imagePath = file.absolutePath,
                        mediaType = when (file.extension.lowercase()) {
                            "png" -> "image/png"
                            "webp" -> "image/webp"
                            else -> "image/jpeg"
                        },
                        pixelWidth = bounds.outWidth.coerceAtLeast(0),
                        pixelHeight = bounds.outHeight.coerceAtLeast(0),
                        createdAt = file.lastModified().takeIf { it > 0 } ?: System.currentTimeMillis()
                    )
                )
            }
    }

    suspend fun insert(illustration: IllustrationEntity): IllustrationEntity {
        val id = dao.insert(illustration)
        val saved = illustration.copy(id = id)
        // 有真实章节锚点的新图直接排进正文；纯书籍级图片仍留在插图廊点开查看。
        if (saved.shouldEmbedInReader()) {
            settingsRepository.setArtEmbedded(saved.bookId, true)
        }
        warmThumbnail(saved.imagePath)
        return saved
    }

    private suspend fun warmThumbnail(imagePath: String) {
        if (imagePath.isBlank()) return
        withContext(Dispatchers.IO) { runCatching { IllustrationThumbnailCache.ensureThumbnail(imagePath) } }
    }

    /** Explicit user acceptance; background annotation assets keep their visibility boundary. */
    suspend fun keepStudioCandidate(illustration: IllustrationEntity, discardSourceAfterSave: Boolean = true, replace: IllustrationEntity? = null): IllustrationEntity {
        val promoted = withContext(Dispatchers.IO) {
            promotePendingIllustration(illustration)
        }
        val saved = if (replace == null) insert(promoted) else {
            val id = dao.replaceInReader(replace, promoted)
            settingsRepository.setArtEmbedded(promoted.bookId, true)
            promoted.copy(id = id, chapterIndex = replace.chapterIndex, charOffset = replace.charOffset,
                textAnchorJson = replace.textAnchorJson, sourceText = replace.sourceText)
        }
        // Retain the original until Room has accepted the new path, so a failed save is retryable.
        warmThumbnail(promoted.imagePath)
        if (discardSourceAfterSave && promoted.imagePath != illustration.imagePath) withContext(Dispatchers.IO) {
            IllustrationThumbnailCache.deleteThumbnail(illustration.imagePath)
            File(illustration.imagePath).delete()
            File("${illustration.imagePath}.recipe.json").delete()
        }
        return saved
    }

    /** A dismissed selection preview stays hidden from Room and is deleted only inside this book's preview dir. */
    suspend fun discardStudioCandidate(bookId: Long, imagePath: String) = withContext(Dispatchers.IO) {
        val annotationsDir = File(context.filesDir, "illustrations/$bookId/annotations").canonicalFile
        val source = File(imagePath)
        val canonical = runCatching { source.canonicalFile }.getOrNull() ?: return@withContext
        if (canonical.parentFile != annotationsDir) return@withContext
        IllustrationThumbnailCache.deleteThumbnail(canonical.absolutePath)
        canonical.delete()
        File("${canonical.absolutePath}.recipe.json").delete()
        Unit
    }

    suspend fun delete(illustration: IllustrationEntity, confirmedUses: Boolean = false) {
        val uses = dao.currentUses(illustration.id)
        check(confirmedUses || uses.isEmpty()) {
            context.getString(com.mozhi.reader.R.string.wb_delete_used_hint, uses.joinToString { "${it.purpose}:${it.chapterIndex?.plus(1) ?: it.characterKey}" })
        }
        dao.deleteWithUses(illustration.id)
        val file = File(illustration.imagePath)
        val root = File(context.filesDir, "illustrations").canonicalFile
        runCatching {
            if (file.canonicalFile.toPath().startsWith(root.toPath())) {
                IllustrationThumbnailCache.deleteThumbnail(file.absolutePath)
                file.delete()
                File("${file.absolutePath}.recipe.json").delete()
            }
        }
    }

    suspend fun setFavorite(id: Long, favorite: Boolean) = dao.setFavorite(id, favorite)

    private companion object {
        val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
    }

    /**
     * Studio previews are deliberately written below `annotations/` so a cancelled or
     * uncommitted generation is hidden from the reader. Once the reader user presses Keep,
     * the same asset becomes a normal embedded illustration. Copy the file (and its recipe
     * sidecar) before publishing the Room row; otherwise AnnotationVisibility will correctly
     * keep the saved row hidden forever.
     */
    private fun promotePendingIllustration(illustration: IllustrationEntity): IllustrationEntity {
        val source = File(illustration.imagePath)
        val annotationsDir = File(context.filesDir, "illustrations/${illustration.bookId}/annotations")
        if (!source.isFile || source.parentFile?.canonicalFile != annotationsDir.canonicalFile) return illustration
        val targetDir = File(context.filesDir, "illustrations/${illustration.bookId}").apply { mkdirs() }
        val target = File(targetDir, source.name).let {
            if (!it.exists()) it else File(targetDir, "${source.nameWithoutExtension}-${System.nanoTime()}.${source.extension}")
        }
        check(runCatching { source.copyTo(target); true }.getOrDefault(false)) { "无法保存插图文件，请重试" }
        val sidecar = File("${source.absolutePath}.recipe.json")
        if (sidecar.isFile) {
            val targetSidecar = File("${target.absolutePath}.recipe.json")
            runCatching {
                sidecar.copyTo(targetSidecar)
            }
        }
        return illustration.copy(imagePath = target.absolutePath)
    }
}

/**
 * 自动排正文只接受能回落到具体章节位置的新图。`charOffset` 的默认 0 本身
 * 不能证明图片属于章首，因此必须同时具备文本锚点或可搜索的原文片段。
 */
internal fun IllustrationEntity.shouldEmbedInReader(): Boolean =
    chapterIndex != null && (textAnchorJson.isNotBlank() || sourceText.isNotBlank())
