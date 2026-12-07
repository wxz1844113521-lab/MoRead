package com.mozhi.reader.core.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/** Durable checkpoints and candidate metadata; credentials are never stored here. */
@Entity(tableName = "novel_workbench_tasks", foreignKeys = [ForeignKey(
    entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"], onDelete = ForeignKey.CASCADE
)], indices = [Index("bookId")])
data class NovelWorkbenchTaskEntity(
    @PrimaryKey val id: String,
    val bookId: Long,
    val chapterIndex: Int,
    val kind: String,
    val assetKey: String,
    val label: String,
    val prompt: String = "",
    val sourceText: String = "",
    val charOffset: Int = 0,
    val scopeEnd: Int = Int.MAX_VALUE,
    val sourceRevision: String,
    val status: String = "PENDING",
    val recipeJson: String = "",
    val candidateJson: String = "",
    val illustrationId: Long? = null,
    val channelName: String = "",
    val error: String = "",
    val createdAt: Long,
    val updatedAt: Long,
    @androidx.room.ColumnInfo(defaultValue = "''") val batchId: String = "",
    @androidx.room.ColumnInfo(defaultValue = "''") val sourceTaskId: String = "",
    @androidx.room.ColumnInfo(defaultValue = "''") val requestSnapshotJson: String = ""
)

/** Immutable characterKey bridges appearance and role ID; display-name edits do not rebind assets. */
@Serializable
@Entity(tableName = "novel_workbench_characters", primaryKeys = ["bookId", "characterKey"],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("bookId")])
data class NovelWorkbenchCharacterEntity(
    val bookId: Long,
    val characterKey: String,
    val name: String,
    val aliases: String = "",
    val description: String = "",
    val appearance: String = "",
    val sinceChapter: Int = 0,
    val confirmed: Boolean = false,
    val appearanceLocked: Boolean = false,
    val voiceLocked: Boolean = false,
    val roleId: Long? = null,
    val updatedAt: Long
)
