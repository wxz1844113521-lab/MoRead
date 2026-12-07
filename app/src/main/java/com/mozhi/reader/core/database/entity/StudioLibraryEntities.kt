package com.mozhi.reader.core.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 可复用的画面素材：人物、场景、物件、画风或自定义片段。
 *
 * 参考图只保存共享图片库里的 [com.mozhi.reader.core.datastore.ReaderImageAsset.id]，
 * 不复制二进制，也不在素材删除时连带删除图片库条目。
 */
@Entity(
    tableName = "studio_materials",
    foreignKeys = [ForeignKey(
        entity = BookEntity::class,
        parentColumns = ["id"],
        childColumns = ["bookId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index(value = ["bookId", "updatedAt"]), Index(value = ["category"])]
)
data class StudioMaterialEntity(
    @PrimaryKey val id: String,
    /** null 表示所有书通用的素材。 */
    val bookId: Long? = null,
    val name: String,
    /** CHARACTER | SCENE | PROP | STYLE | OTHER */
    val category: String = "OTHER",
    /**
     * 素材形态：CHARACTER（角色，按身体部位分层）或 OUTFIT（服装，按穿戴部位分层）。
     * 其它值沿用 [category] 的扁平写法，只用 [positive] / [negative]。
     */
    val kind: String = "OTHER",
    /** JSON 对象，键是部位名，值是 `通用tags|[状态]tags` 分层文本。 */
    val partsJson: String = "{}",
    /** 素材宏的无后缀调用（`$名称$`）展开的专属触发词。 */
    val trigger: String = "",
    /** 逗号分隔的别名，`$别名-宏-状态$` 同样可调用。 */
    val aliases: String = "",
    val description: String = "",
    /** JSON 字符串数组，角色绑定的服装素材 id。 */
    val boundOutfitIds: String = "[]",
    /** ALWAYS | KEYWORD：决定素材是否随上下文自动带入。 */
    val triggerMode: String = "ALWAYS",
    val enabled: Boolean = true,
    val positive: String = "",
    val negative: String = "",
    val notes: String = "",
    val tags: String = "",
    /** JSON 字符串数组，元素是共享图片库的图片 ID。 */
    val referenceIds: String = "[]",
    val favorite: Boolean = false,
    val useCount: Int = 0,
    val createdAt: Long,
    val updatedAt: Long
)

/**
 * 素材宏规则：把 `$名称-宏-状态$` 里的「宏」映射到一组部位。
 *
 * 内置规则只在首次建库时写入，之后用户可以改名、改部位或删除；[builtin] 只用于
 * 区分来源与提供「恢复默认」，不限制编辑。
 */
@Entity(
    tableName = "studio_macro_rules",
    indices = [Index(value = ["kind", "name"]), Index(value = ["kind", "sortOrder"])]
)
data class StudioMacroRuleEntity(
    @PrimaryKey val id: String,
    /** CHARACTER | OUTFIT */
    val kind: String,
    val name: String,
    val description: String = "",
    /** JSON 字符串数组，元素是部位键。 */
    val targetPartsJson: String = "[]",
    val sortOrder: Int = 0,
    val builtin: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long
)

/**
 * 生图提示词通道：命中触发条件时把一段说明拼进交给生图助手的系统提示词。
 *
 * 与素材宏不同，通道只影响「怎么写提示词」，不会进入最终送给出图模型的 tags。
 */
@Entity(
    tableName = "studio_prompt_channels",
    indices = [Index(value = ["kind"]), Index(value = ["enabled"])]
)
data class StudioPromptChannelEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** STORY | CHARACTER | MATERIAL */
    val kind: String = "STORY",
    /** ALWAYS | KEYWORD | REGEX */
    val triggerMode: String = "ALWAYS",
    val keywords: String = "",
    val scanDepth: Int = 2,
    /** 0 = 系统提示词前段，1 = 系统提示词后段。 */
    val position: Int = 1,
    val depth: Int = 0,
    /** 0 = system，1 = user。 */
    val role: Int = 0,
    val sortOrder: Int = 10,
    val content: String = "",
    val enabled: Boolean = true,
    val builtin: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long
)

/**
 * 按需安装的 Danbooru / 自定义标签词库分片。
 *
 * 词库只用于输入框补全，不会进入任何生图请求或模型上下文。
 */
@Entity(
    tableName = "studio_lexicon_packs",
    indices = [Index(value = ["name"]), Index(value = ["enabled"])]
)
data class StudioLexiconPackEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** GENERAL | CHARACTER | ARTIST | COPYRIGHT | META | CUSTOM */
    val category: String = "CUSTOM",
    val sourceName: String = "",
    val entryCount: Int = 0,
    val enabled: Boolean = true,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "studio_lexicon_entries",
    foreignKeys = [ForeignKey(
        entity = StudioLexiconPackEntity::class,
        parentColumns = ["id"],
        childColumns = ["packId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [
        Index(value = ["packId"]),
        Index(value = ["tag"]),
        Index(value = ["label"]),
        Index(value = ["packId", "tag"], unique = true)
    ]
)
data class StudioLexiconEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packId: String,
    val tag: String,
    /** 中文说明或别名，可为空。 */
    val label: String = "",
    /** 逗号分隔的别名 / 缩写，用于补全检索，不进入提示词。 */
    val aliases: String = "",
    val category: String = "CUSTOM",
    /** Danbooru 使用热度；导入时没有该列则为 0。 */
    val weight: Int = 0
)
