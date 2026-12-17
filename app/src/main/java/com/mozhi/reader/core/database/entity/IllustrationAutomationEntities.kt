package com.mozhi.reader.core.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "illustration_automation_policies",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"], onDelete = ForeignKey.CASCADE)]
)
data class IllustrationAutomationPolicyEntity(
    @PrimaryKey val bookId: Long,
    val mode: String = "MANUAL",
    val density: String = "ADAPTIVE",
    // 每日图片上限已取消；数据库列保留以兼容旧安装。
    val dailyImageLimit: Int = 0,
    val preGenerateChapters: Int = 1,
    val wifiOnly: Boolean = false,
    val pauseOnLowBattery: Boolean = false,
    val immersiveAuthorized: Boolean = false,
    val updatedAt: Long
)

@Entity(
    tableName = "illustration_automation_tasks",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["bookId", "chapterIndex", "sourceFingerprint"], unique = true), Index(value = ["bookId", "status"])]
)
data class IllustrationAutomationTaskEntity(
    @PrimaryKey val id: String,
    val bookId: Long,
    val chapterIndex: Int,
    val sourceFingerprint: String,
    val mode: String,
    val origin: String,
    val status: String,
    val sessionId: String = "",
    val expectedImages: Int = 0,
    val generatedImages: Int = 0,
    val adoptedImages: Int = 0,
    val error: String = "",
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "illustration_automation_image_usage",
    primaryKeys = ["bookId", "localDate", "generationKey"],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["bookId", "localDate"])]
)
data class IllustrationAutomationImageUsageEntity(
    val bookId: Long,
    val localDate: String,
    val generationKey: String,
    val recordedAt: Long
)
