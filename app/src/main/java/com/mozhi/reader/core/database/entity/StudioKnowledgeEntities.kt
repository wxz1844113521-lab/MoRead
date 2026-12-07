package com.mozhi.reader.core.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 可复用的生图提示词。bookId 为 null 表示全书通用；HISTORY 由提交前自动留存，
 * FAVORITE / CUSTOM 由用户显式收藏或新建。提示词是独立资产，删书不删全局条目。
 */
@Entity(
    tableName = "image_prompts",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"],
        onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["bookId", "updatedAt"]), Index(value = ["kind"])]
)
data class ImagePromptEntity(
    @PrimaryKey val id: String,
    val bookId: Long? = null,
    val title: String = "",
    val positive: String,
    val negative: String = "",
    /** CUSTOM | FAVORITE | HISTORY */
    val kind: String = "CUSTOM",
    val sourceText: String = "",
    val stylePresetId: String = "",
    val recipeJson: String = "",
    val imagePath: String = "",
    val useCount: Int = 0,
    val createdAt: Long,
    val updatedAt: Long
)

/**
 * 按章保存的结构化理解结果。正文只读：这里存的是对原文的引用（UTF-16 区间 + 引文），
 * 重新分析不会改写 books/chapters。scopeEnd 记录生成时的阅读边界，用于防剧透校验。
 */
@Entity(
    tableName = "chapter_analyses",
    primaryKeys = ["bookId", "chapterIndex"],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"],
        onDelete = ForeignKey.CASCADE)],
    indices = [Index("bookId")]
)
data class ChapterAnalysisEntity(
    val bookId: Long,
    val chapterIndex: Int,
    val sourceRevision: String,
    val sourceHash: String,
    val scopeEnd: Int,
    val modelKey: String,
    val modelLabel: String,
    val promptVersion: Int,
    /** READY | FAILED */
    val status: String,
    val contentJson: String,
    val editedAt: Long = 0,
    val createdAt: Long,
    val updatedAt: Long
)

/**
 * AI 发现的关键画面候选。默认只是建议，用户确认后才进入生图队列，避免自动扣费。
 */
@Entity(
    tableName = "illustration_candidates",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"],
        onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["bookId", "chapterIndex"]), Index(value = ["bookId", "status"])]
)
data class IllustrationCandidateEntity(
    @PrimaryKey val id: String,
    val bookId: Long,
    val chapterIndex: Int,
    val startCharOffset: Int,
    val endCharOffset: Int,
    val sourceText: String,
    val title: String = "",
    val description: String = "",
    val prompt: String = "",
    val negative: String = "",
    /** JSON 字符串数组，人物 identity。 */
    val castKeys: String = "[]",
    val sceneName: String = "",
    /** PENDING | QUEUED | GENERATING | DONE | FAILED | CANCELLED */
    val status: String = "PENDING",
    val illustrationId: Long? = null,
    val error: String = "",
    val createdAt: Long,
    val updatedAt: Long
)

/** 场景资料：同一地点再次生图时复用描述与参考图。 */
@Entity(
    tableName = "scene_profiles",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"],
        onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["bookId", "name"])]
)
data class SceneProfileEntity(
    @PrimaryKey val id: String,
    val bookId: Long,
    val name: String,
    val description: String = "",
    val styleJson: String = "",
    /** JSON 字符串数组，图片资产 ID。 */
    val referenceIds: String = "[]",
    val chapterIndex: Int? = null,
    val notes: String = "",
    val createdAt: Long,
    val updatedAt: Long
)

/**
 * 人物的稳定身份层：用户改过的姓名、别称、备注。人物外貌版本仍在 character_looks，
 * 音色仍在 audiobook_roles；这里只解决「同名不同书」「改名丢音色」「合并人物」。
 */
@Entity(
    tableName = "character_profiles",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"],
        onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["bookId", "characterKey"], unique = true)]
)
data class CharacterProfileEntity(
    @PrimaryKey val id: String,
    val bookId: Long,
    val characterKey: String,
    val displayName: String,
    val aliases: String = "",
    val notes: String = "",
    val hair: String = "",
    val clothing: String = "",
    val body: String = "",
    /** 非空表示已并入另一人物，旧引用仍可解析。 */
    val mergedInto: String = "",
    val createdAt: Long,
    val updatedAt: Long
)
