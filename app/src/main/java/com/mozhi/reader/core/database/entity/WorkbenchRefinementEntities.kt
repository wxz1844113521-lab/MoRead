package com.mozhi.reader.core.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(tableName = "vn_reading_progress", primaryKeys = ["bookId"], foreignKeys = [ForeignKey(
    entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"], onDelete = ForeignKey.CASCADE)])
data class VnReadingProgressEntity(
    val bookId: Long, val chapterIndex: Int, val charOffset: Int, val anchorJson: String,
    val sourceRevision: String, val beatIndex: Int, val updatedAt: Long
)

/** Versions are retained. Only one image is current for a particular use, not for the entire book. */
@Entity(tableName = "illustration_uses", primaryKeys = ["bookId", "useKey", "illustrationId"],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = IllustrationEntity::class, parentColumns = ["id"], childColumns = ["illustrationId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("bookId"), Index("illustrationId")])
data class IllustrationUseEntity(
    val bookId: Long, val useKey: String, val illustrationId: Long, val chapterIndex: Int?,
    val charOffset: Int, val anchorJson: String, val purpose: String, val characterKey: String,
    val current: Boolean = true, val updatedAt: Long
)

@Entity(tableName = "generation_preferences", primaryKeys = ["bookId", "assetType"], foreignKeys = [ForeignKey(
    entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"], onDelete = ForeignKey.CASCADE)], indices = [Index("bookId")])
data class GenerationPreferenceEntity(val bookId: Long, val assetType: String, val draftJson: String)

@Entity(tableName = "workbench_execution", primaryKeys = ["bookId"], foreignKeys = [ForeignKey(
    entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"], onDelete = ForeignKey.CASCADE)])
data class WorkbenchExecutionEntity(val bookId: Long, val paused: Boolean = false)
