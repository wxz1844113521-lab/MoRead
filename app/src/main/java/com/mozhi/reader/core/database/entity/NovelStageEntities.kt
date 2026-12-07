package com.mozhi.reader.core.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * 一章的整理结果（读小说叠加层，移植自 CicaTavern 的读小说模式，AGPL-3.0）：
 * 模型读一遍原文，回答每处引号谁在说、什么表情，故事移到哪，哪一幕值得画一张 CG。
 * [marksJson] 存 lines/places/cg；[sourceRevision] 对全书文本修订号，文本变了作废。
 */
@Entity(
    tableName = "chapter_stage_marks",
    primaryKeys = ["bookId", "chapterIndex"],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"],
        onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["bookId"])]
)
data class ChapterStageMarkEntity(
    val bookId: Long,
    val chapterIndex: Int,
    val sourceRevision: String,
    /** DONE / FAILED。 */
    val status: String,
    val error: String? = null,
    val marksJson: String = "",
    /** CG 画好后指向插图行；null 是还没画。 */
    val cgIllustrationId: Long? = null,
    val updatedAt: Long,
    @androidx.room.ColumnInfo(defaultValue = "2147483647")
    val scopeEnd: Int = Int.MAX_VALUE
)

/**
 * 舞台资产：地点的背景（横版）与人物的立绘（竖版白底）。与 Cica 的场景/立绘图库对应；
 * 图本身存在插图表（书籍级，不进正文），这里按「地点名/人物名」索引供舞台与叠加层复用。
 */
@Entity(
    tableName = "stage_art_assets",
    primaryKeys = ["bookId", "kind", "name"],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"],
        onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["bookId"])]
)
data class StageArtAssetEntity(
    val bookId: Long,
    /** BACKGROUND / SPRITE。 */
    val kind: String,
    val name: String,
    val illustrationId: Long,
    val prompt: String = "",
    val createdAt: Long
)
