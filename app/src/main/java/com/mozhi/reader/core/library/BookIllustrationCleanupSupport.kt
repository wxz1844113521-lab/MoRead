package com.mozhi.reader.core.library

import android.content.Context
import androidx.room.withTransaction
import com.mozhi.reader.ai.media.CharacterAnchorStore
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.media.IllustrationThumbnailCache
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Deletes all generated AI illustrations, thumbnails, anchors, and DB rows for one book. */
internal object BookIllustrationCleanupSupport {
    suspend fun clear(context: Context, database: MoReadDatabase, bookId: Long): Long =
        BookContentMutation.withBook(bookId) {
            withContext(Dispatchers.IO) {
                val dir = File(context.filesDir, "illustrations/$bookId")
                val thumbDir = File(context.filesDir, "illustrations/thumbs/book-$bookId")
                val beforeBytes = dirSize(dir) + dirSize(thumbDir)
                val dao = database.illustrationDao()
                val rows = dao.getForBook(bookId)
                database.withTransaction { rows.forEach { dao.deleteWithUses(it.id) } }
                runCatching { dir.deleteRecursively() }
                runCatching { IllustrationThumbnailCache.clearBookThumbnails(context.filesDir, bookId) }
                runCatching { CharacterAnchorStore.forContext(context).clearBook(bookId) }
                val afterBytes = dirSize(dir) + dirSize(thumbDir)
                (beforeBytes - afterBytes).coerceAtLeast(0L)
            }
        }

    private fun dirSize(root: File): Long =
        if (!root.exists()) 0L else root.walkTopDown().filter(File::isFile).sumOf(File::length)
}
