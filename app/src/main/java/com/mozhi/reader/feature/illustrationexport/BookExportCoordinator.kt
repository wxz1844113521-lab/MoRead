package com.mozhi.reader.feature.illustrationexport

import android.content.Context
import android.net.Uri
import com.mozhi.reader.ai.director.DirectorPresetStore
import com.mozhi.reader.core.backup.PortableBookArchive
import com.mozhi.reader.core.backup.PortableBookArchiveInput
import com.mozhi.reader.core.backup.PortableBookArchiveInputResource
import com.mozhi.reader.core.backup.PortableBookIllustration
import com.mozhi.reader.core.backup.PortableBookMetadata
import com.mozhi.reader.core.backup.PortableBookManifest
import com.mozhi.reader.core.backup.ParsedPortableBookArchive
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.ChapterEntity
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.lorebook.LoreRepository
import com.mozhi.reader.core.lorebook.LoreScope
import com.mozhi.reader.core.media.AdoptedIllustrationAlbumItem
import com.mozhi.reader.core.media.IllustrationAlbumExporter
import com.mozhi.reader.core.media.IllustrationAlbumSelection
import com.mozhi.reader.feature.importer.EpubExportCover
import com.mozhi.reader.feature.importer.EpubExportImage
import com.mozhi.reader.feature.importer.EpubGenerator
import com.mozhi.reader.feature.importer.TxtChapter
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

data class PortableBookImportPreview(
    val title: String,
    val author: String,
    val illustrationCount: Int,
    val resourceCount: Int,
    val configurationIncluded: Boolean
) {
    companion object {
        fun from(archive: ParsedPortableBookArchive) = from(archive.manifest)

        fun from(manifest: PortableBookManifest) = PortableBookImportPreview(
            title = manifest.title,
            author = manifest.author,
            illustrationCount = manifest.illustrations.size,
            resourceCount = manifest.resources.size,
            configurationIncluded = manifest.configurationJson != "{}"
        )
    }
}

@Singleton
class BookExportCoordinator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val library: LibraryRepository,
    private val illustrations: IllustrationRepository,
    private val epubGenerator: EpubGenerator,
    private val imageConsistency: ImageConsistencyRepository,
    private val automation: IllustrationAutomationRepository
) {
    /**
     * Exports an EPUB. [chapterRange] limits chapters (and their adopted illustrations) to an inclusive
     * chapterIndex range; null keeps the whole book.
     */
    suspend fun exportEpub(bookId: Long, destination: Uri, chapterRange: IntRange? = null) = withContext(Dispatchers.IO) {
        val snapshot = snapshot(bookId)
        val chapters = snapshot.chapters.filter { chapterRange == null || it.chapterIndex in chapterRange }
        require(chapters.isNotEmpty()) { "EXPORT_NO_CHAPTERS" }
        val selected = snapshot.adopted.filter { it.chapterIndex in chapters.map(ChapterEntity::chapterIndex) }
        val images = selected.map { image ->
            EpubExportImage(
                id = image.exportItemId(),
                chapterIndex = requireNotNull(image.chapterIndex),
                charOffset = requireNotNull(image.charOffset),
                file = existingFile(image.imagePath),
                mediaType = image.mediaTypeOrInfer(),
                altText = image.displayName.ifBlank { image.prompt.take(120) }
            )
        }
        val cover = snapshot.book.coverPath?.let(::existingFile)?.let { file ->
            mediaType(file)?.let { EpubExportCover(file, it) }
        }
        val output = File.createTempFile("moread-epub-", ".epub", context.cacheDir)
        try {
            epubGenerator.generate(
                outputFile = output,
                title = snapshot.book.title,
                author = snapshot.book.author,
                chapters = chapters.map { chapter ->
                    TxtChapter(chapter.chapterIndex, chapter.title, snapshot.text.getValue(chapter.chapterIndex), 0,
                        snapshot.text.getValue(chapter.chapterIndex).length)
                },
                images = images,
                cover = cover
            )
            copyToDestination(output, destination)
        } finally {
            output.delete()
        }
    }

    suspend fun exportAlbum(bookId: Long, destination: Uri) = withContext(Dispatchers.IO) {
        val snapshot = snapshot(bookId)
        val selection = IllustrationAlbumSelection.fromAdopted(snapshot.adopted.map { image ->
            AdoptedIllustrationAlbumItem(
                id = image.exportItemId(),
                displayName = image.displayName.ifBlank { "Illustration-${image.id}" },
                chapterIndex = requireNotNull(image.chapterIndex),
                chapterTitle = snapshot.chapters.firstOrNull { it.chapterIndex == image.chapterIndex }?.title.orEmpty(),
                charOffset = requireNotNull(image.charOffset),
                imageFile = existingFile(image.imagePath),
                mediaType = image.mediaTypeOrInfer(),
                adoptedAt = image.createdAt
            )
        })
        val output = File.createTempFile("moread-album-", ".zip", context.cacheDir)
        try {
            IllustrationAlbumExporter.export(selection, snapshot.book.title, output)
            copyToDestination(output, destination)
        } finally {
            output.delete()
        }
    }

    suspend fun exportPortableBook(bookId: Long, destination: Uri) = withContext(Dispatchers.IO) {
        val snapshot = snapshot(bookId)
        val fingerprint = digest(buildString {
            append(snapshot.book.title).append('\n').append(snapshot.book.author).append('\n')
            snapshot.chapters.forEach { chapter ->
                append(chapter.chapterIndex).append(':').append(snapshot.text.getValue(chapter.chapterIndex)).append('\n')
            }
        })
        val resources = mutableListOf<PortableBookArchiveInputResource>()
        val coverResourceId = snapshot.book.coverPath?.let(::existingFile)
            ?.takeIf { mediaType(it) != null }?.let { file ->
            val type = requireNotNull(mediaType(file))
            resources += PortableBookArchiveInputResource("cover", "cover.${type.fileExtension()}", type,
                "cover", file = file)
            "cover"
        }
        val portableImages = snapshot.adopted.mapIndexed { index, image ->
            val file = existingFile(image.imagePath)
            val type = image.mediaTypeOrInfer()
            val resourceId = "illustration-${image.exportItemId()}"
            resources += PortableBookArchiveInputResource(resourceId,
                "illustrations/${(index + 1).toString().padStart(4, '0')}.${type.fileExtension()}",
                type, "adopted-illustration", file = file)
            PortableBookIllustration(resourceId, requireNotNull(image.chapterIndex), requireNotNull(image.charOffset),
                image.displayName.ifBlank { "Illustration-${image.id}" }, image.prompt.take(240))
        }
        val input = PortableBookArchiveInput(
            metadata = PortableBookMetadata(
                stableBookId = "book-$fingerprint",
                sourceFingerprint = fingerprint,
                title = snapshot.book.title,
                author = snapshot.book.author,
                configurationJson = PortableBookConfigurationMapper.encode(
                    title = snapshot.book.title,
                    style = imageConsistency.style(bookId),
                    looks = imageConsistency.looks(bookId),
                    policy = automation.policy(bookId),
                    loreEntries = loreRepository().list().entries.filter { entry ->
                        entry.scope == LoreScope.BOOK && entry.bookId == bookId
                    },
                    directorPresets = directorPresetStore().load().presets.filterNot { it.builtIn }
                )
            ),
            coverResourceId = coverResourceId,
            illustrations = portableImages,
            resources = resources
        )
        context.contentResolver.openOutputStream(destination, "w")?.use { PortableBookArchive.write(input, it) }
            ?: error("EXPORT_DESTINATION_UNAVAILABLE")
    }

    suspend fun previewPortableBook(source: Uri): PortableBookImportPreview = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(source) ?: error("IMPORT_SOURCE_UNAVAILABLE")
        PortableBookImportPreview.from(PortableBookArchive.inspect(input))
    }

    /** Pure preview: parses, validates and plans without writing any bookshelf or configuration state. */
    suspend fun previewPortableConfiguration(
        bookId: Long,
        configurationJson: String,
        strategy: PortableConfigConflictStrategy = PortableConfigConflictStrategy.MERGE_KEEP_EXISTING
    ): PortableConfigurationPreviewSummary = withContext(Dispatchers.IO) {
        val snapshot = PortableBookConfigurationRestorer.parse(configurationJson)
        val plan = PortableConfigurationMergePlanner.plan(snapshot, localConfiguration(bookId), strategy, bookId)
        PortableConfigurationMergePlanner.summarize(snapshot, plan)
    }

    /**
     * Restores a portable configuration snapshot into [bookId]. Every item is parsed, validated and planned
     * before the first write; only planned additions (or overwrites under OVERWRITE_MATCHING) are persisted.
     */
    suspend fun restorePortableConfiguration(
        bookId: Long,
        configurationJson: String,
        strategy: PortableConfigConflictStrategy = PortableConfigConflictStrategy.MERGE_KEEP_EXISTING,
        now: Long = System.currentTimeMillis()
    ): PortableConfigurationRestoreResult = withContext(Dispatchers.IO) {
        require(bookId > 0) { "RESTORE_BOOK_NOT_FOUND" }
        val snapshot = PortableBookConfigurationRestorer.parse(configurationJson)
        val plan = PortableConfigurationMergePlanner.plan(snapshot, localConfiguration(bookId), strategy, bookId)
        plan.automationToApply?.validate()
        plan.looksToApply.forEach { look ->
            require(look.characterKey.isNotBlank() && look.sinceChapter >= 0 &&
                look.natural.length <= 12_000 && look.tags.length <= 12_000) { "INVALID_RESTORE_LOOK" }
        }
        val lore = loreRepository()
        if (plan.loreEntriesToApply.isNotEmpty()) {
            val library = lore.list()
            require(library.warning == null) { library.warning.orEmpty() }
        }
        // All validation is complete before the first persistence call.
        plan.styleToApply?.let { imageConsistency.saveStyle(bookId, it) }
        plan.looksToApply.forEach { imageConsistency.saveLook(bookId, it) }
        plan.automationToApply?.let { automation.savePolicy(bookId, it, now) }
        plan.loreEntriesToApply.forEach { entry ->
            lore.upsert(entry.copy(scope = LoreScope.BOOK, bookId = bookId))
        }
        plan.directorPresetsToApply.forEach { preset ->
            directorPresetStore().savePreset(preset.copy(builtIn = false))
        }
        PortableConfigurationRestoreResult(
            summary = PortableConfigurationMergePlanner.summarize(snapshot, plan),
            appliedCount = plan.appliedItemCount
        )
    }

    private suspend fun localConfiguration(bookId: Long): PortableLocalConfiguration {
        val hasStoredStyle = imageConsistency.dao.style(bookId) != null
        val existingStyle = if (hasStoredStyle) imageConsistency.style(bookId) else null
        val existingPolicy = automation.policy(bookId).takeIf { it != com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy() }
        return PortableLocalConfiguration(
            style = existingStyle,
            looks = imageConsistency.looks(bookId),
            automation = existingPolicy,
            loreEntries = loreRepository().list().entries.filter { entry ->
                entry.scope == LoreScope.BOOK && entry.bookId == bookId
            },
            directorPresets = directorPresetStore().load().presets
        )
    }

    private fun loreRepository(): LoreRepository = LoreRepository.privateStorage(context)

    private fun directorPresetStore(): DirectorPresetStore =
        DirectorPresetStore(File(context.filesDir, "nai-director"))

    private suspend fun snapshot(bookId: Long): BookSnapshot {
        val book = library.observeBook(bookId).first() ?: error("EXPORT_BOOK_NOT_FOUND")
        require(book.removedAt == 0L) { "EXPORT_BOOK_CONTENT_REMOVED" }
        val chapters = library.observeChapters(bookId).first().sortedBy(ChapterEntity::chapterIndex)
        val text = chapters.associate { chapter ->
            chapter.chapterIndex to library.readChapterTextStrict(bookId, chapter)
        }
        val adopted = illustrations.observeForReader(bookId).first()
            .filter { it.chapterIndex != null && it.charOffset != null }
        adopted.forEach { image ->
            existingFile(image.imagePath)
            image.mediaTypeOrInfer()
        }
        return BookSnapshot(book, chapters, text, adopted)
    }

    private fun copyToDestination(source: File, destination: Uri) {
        val output = context.contentResolver.openOutputStream(destination, "w") ?: error("EXPORT_DESTINATION_UNAVAILABLE")
        source.inputStream().buffered().use { input -> output.buffered().use { target -> input.copyTo(target) } }
    }

    private fun existingFile(path: String): File = File(path).also {
        require(it.isFile && it.length() > 0L) { "EXPORT_IMAGE_MISSING_OR_EMPTY" }
    }

    private fun mediaType(file: File): String? = when (file.extension.lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        else -> null
    }

    private fun IllustrationEntity.mediaTypeOrInfer(): String = mediaType?.takeIf { it in IMAGE_TYPES }
        ?: mediaType(existingFile(imagePath))
        ?: error("EXPORT_UNSUPPORTED_IMAGE_FORMAT")

    private fun IllustrationEntity.exportItemId(): String =
        "${id}-${chapterIndex ?: -1}-${charOffset ?: -1}"

    private fun String.fileExtension(): String = when (this) {
        "image/png" -> "png"
        "image/jpeg" -> "jpg"
        else -> error("EXPORT_UNSUPPORTED_IMAGE_FORMAT")
    }

    private fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private data class BookSnapshot(
        val book: BookEntity,
        val chapters: List<ChapterEntity>,
        val text: Map<Int, String>,
        val adopted: List<IllustrationEntity>
    )

    private companion object {
        val IMAGE_TYPES = setOf("image/jpeg", "image/png")
    }
}
