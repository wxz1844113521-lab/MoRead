package com.mozhi.reader.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object DatabaseMigrations {
    val Migration44To45: Migration = object : Migration(44, 45) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS illustration_automation_policies (bookId INTEGER NOT NULL PRIMARY KEY, mode TEXT NOT NULL, density TEXT NOT NULL, dailyImageLimit INTEGER NOT NULL, preGenerateChapters INTEGER NOT NULL, wifiOnly INTEGER NOT NULL, pauseOnLowBattery INTEGER NOT NULL, immersiveAuthorized INTEGER NOT NULL, updatedAt INTEGER NOT NULL, FOREIGN KEY(bookId) REFERENCES books(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
            db.execSQL("CREATE TABLE IF NOT EXISTS illustration_automation_tasks (id TEXT NOT NULL PRIMARY KEY, bookId INTEGER NOT NULL, chapterIndex INTEGER NOT NULL, sourceFingerprint TEXT NOT NULL, mode TEXT NOT NULL, origin TEXT NOT NULL, status TEXT NOT NULL, sessionId TEXT NOT NULL, expectedImages INTEGER NOT NULL, generatedImages INTEGER NOT NULL, adoptedImages INTEGER NOT NULL, error TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, FOREIGN KEY(bookId) REFERENCES books(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_illustration_automation_tasks_bookId_chapterIndex_sourceFingerprint ON illustration_automation_tasks(bookId, chapterIndex, sourceFingerprint)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_illustration_automation_tasks_bookId_status ON illustration_automation_tasks(bookId, status)")
            db.execSQL("CREATE TABLE IF NOT EXISTS illustration_automation_image_usage (bookId INTEGER NOT NULL, localDate TEXT NOT NULL, generationKey TEXT NOT NULL, recordedAt INTEGER NOT NULL, PRIMARY KEY(bookId, localDate, generationKey), FOREIGN KEY(bookId) REFERENCES books(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_illustration_automation_image_usage_bookId_localDate ON illustration_automation_image_usage(bookId, localDate)")
        }
    }
    val Migration43To44: Migration = AudiobookCharacterMigration
    val Migration42To43 = object : Migration(42, 43) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE illustrations ADD COLUMN displayName TEXT NOT NULL DEFAULT ''")
        }
    }
    val Migration41To42 = object : Migration(41, 42) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS vn_reading_progress (bookId INTEGER NOT NULL PRIMARY KEY, chapterIndex INTEGER NOT NULL, charOffset INTEGER NOT NULL, anchorJson TEXT NOT NULL, sourceRevision TEXT NOT NULL, beatIndex INTEGER NOT NULL, updatedAt INTEGER NOT NULL, FOREIGN KEY(bookId) REFERENCES books(id) ON DELETE CASCADE)")
            db.execSQL("CREATE TABLE IF NOT EXISTS illustration_uses (bookId INTEGER NOT NULL, useKey TEXT NOT NULL, illustrationId INTEGER NOT NULL, chapterIndex INTEGER, charOffset INTEGER NOT NULL, anchorJson TEXT NOT NULL, purpose TEXT NOT NULL, characterKey TEXT NOT NULL, current INTEGER NOT NULL, updatedAt INTEGER NOT NULL, PRIMARY KEY(bookId,useKey,illustrationId), FOREIGN KEY(bookId) REFERENCES books(id) ON DELETE CASCADE, FOREIGN KEY(illustrationId) REFERENCES illustrations(id) ON DELETE CASCADE)")
            db.execSQL("CREATE INDEX index_illustration_uses_bookId ON illustration_uses(bookId)")
            db.execSQL("CREATE INDEX index_illustration_uses_illustrationId ON illustration_uses(illustrationId)")
            db.execSQL("CREATE TABLE IF NOT EXISTS generation_preferences (bookId INTEGER NOT NULL, assetType TEXT NOT NULL, draftJson TEXT NOT NULL, PRIMARY KEY(bookId,assetType), FOREIGN KEY(bookId) REFERENCES books(id) ON DELETE CASCADE)")
            db.execSQL("CREATE INDEX index_generation_preferences_bookId ON generation_preferences(bookId)")
            db.execSQL("CREATE TABLE IF NOT EXISTS workbench_execution (bookId INTEGER NOT NULL PRIMARY KEY, paused INTEGER NOT NULL, FOREIGN KEY(bookId) REFERENCES books(id) ON DELETE CASCADE)")
            db.execSQL("ALTER TABLE novel_workbench_tasks ADD COLUMN batchId TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE novel_workbench_tasks ADD COLUMN sourceTaskId TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE novel_workbench_tasks ADD COLUMN requestSnapshotJson TEXT NOT NULL DEFAULT ''")
            db.execSQL("UPDATE novel_workbench_tasks SET batchId = 'legacy:' || bookId")
            db.execSQL("INSERT INTO workbench_execution SELECT DISTINCT bookId, 1 FROM novel_workbench_tasks WHERE status = 'PAUSED'")
            // Only explicit source anchors and CG pointers are evidence of chapter use.
            db.execSQL("INSERT OR IGNORE INTO illustration_uses SELECT bookId, 'inline:' || id, id, chapterIndex, COALESCE(charOffset,0), textAnchorJson, 'INLINE', '', 1, createdAt FROM illustrations WHERE chapterIndex IS NOT NULL AND id NOT IN (SELECT cgIllustrationId FROM chapter_stage_marks WHERE cgIllustrationId IS NOT NULL)")
            db.execSQL("INSERT OR IGNORE INTO illustration_uses SELECT m.bookId, 'CG:' || m.chapterIndex, i.id, m.chapterIndex, COALESCE(i.charOffset,0), i.textAnchorJson, 'CG', '', 1, m.updatedAt FROM chapter_stage_marks m JOIN illustrations i ON i.id = m.cgIllustrationId AND i.bookId = m.bookId")
            db.execSQL("INSERT OR IGNORE INTO illustration_uses SELECT a.bookId, a.kind || ':' || a.name, i.id, NULL, 0, '', a.kind, CASE WHEN a.kind IN ('SPRITE','SPRITE_OUTFIT') THEN a.name ELSE '' END, 1, a.createdAt FROM stage_art_assets a JOIN illustrations i ON i.id = a.illustrationId AND i.bookId = a.bookId")
        }
    }
    val Migration40To41 = object : Migration(40, 41) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `chapter_stage_marks` ADD COLUMN `scopeEnd` INTEGER NOT NULL DEFAULT 2147483647")
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS `novel_workbench_tasks` (
                    `id` TEXT NOT NULL PRIMARY KEY, `bookId` INTEGER NOT NULL, `chapterIndex` INTEGER NOT NULL,
                    `kind` TEXT NOT NULL, `assetKey` TEXT NOT NULL, `label` TEXT NOT NULL, `prompt` TEXT NOT NULL,
                    `sourceText` TEXT NOT NULL, `charOffset` INTEGER NOT NULL, `scopeEnd` INTEGER NOT NULL,
                    `sourceRevision` TEXT NOT NULL, `status` TEXT NOT NULL, `recipeJson` TEXT NOT NULL,
                    `candidateJson` TEXT NOT NULL, `illustrationId` INTEGER, `channelName` TEXT NOT NULL,
                    `error` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL,
                    FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
            """.trimIndent())
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_novel_workbench_tasks_bookId` ON `novel_workbench_tasks` (`bookId`)")
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS `novel_workbench_characters` (
                    `bookId` INTEGER NOT NULL, `characterKey` TEXT NOT NULL, `name` TEXT NOT NULL,
                    `aliases` TEXT NOT NULL, `description` TEXT NOT NULL, `appearance` TEXT NOT NULL,
                    `sinceChapter` INTEGER NOT NULL, `confirmed` INTEGER NOT NULL, `appearanceLocked` INTEGER NOT NULL,
                    `voiceLocked` INTEGER NOT NULL, `roleId` INTEGER, `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`bookId`, `characterKey`),
                    FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
            """.trimIndent())
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_novel_workbench_characters_bookId` ON `novel_workbench_characters` (`bookId`)")
        }
    }
    /**
     * 读小说叠加层（移植自 CicaTavern 的读小说模式，AGPL-3.0）：
     * 一章的整理结果（谁说话、什么表情、移到哪、哪一幕画 CG）与舞台资产（背景/立绘）。
     */
    val Migration39To40 = object : Migration(39, 40) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `chapter_stage_marks` (
                    `bookId` INTEGER NOT NULL,
                    `chapterIndex` INTEGER NOT NULL,
                    `sourceRevision` TEXT NOT NULL,
                    `status` TEXT NOT NULL,
                    `error` TEXT,
                    `marksJson` TEXT NOT NULL,
                    `cgIllustrationId` INTEGER,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`bookId`, `chapterIndex`),
                    FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_chapter_stage_marks_bookId` ON `chapter_stage_marks` (`bookId`)")
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `stage_art_assets` (
                    `bookId` INTEGER NOT NULL,
                    `kind` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `illustrationId` INTEGER NOT NULL,
                    `prompt` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    PRIMARY KEY(`bookId`, `kind`, `name`),
                    FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_stage_art_assets_bookId` ON `stage_art_assets` (`bookId`)")
        }
    }

    /**
     * 素材分层与宏工作台。
     *
     * 旧素材的 positive/negative/tags/notes 原样保留，新字段一律给默认值；
     * 新增的宏规则与提示词通道是独立表，升级不会改动已保存的提示词或阅读数据。
     */
    val Migration38To39 = object : Migration(38, 39) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `studio_materials` ADD COLUMN `kind` TEXT NOT NULL DEFAULT 'OTHER'")
            db.execSQL("ALTER TABLE `studio_materials` ADD COLUMN `partsJson` TEXT NOT NULL DEFAULT '{}'")
            db.execSQL("ALTER TABLE `studio_materials` ADD COLUMN `trigger` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `studio_materials` ADD COLUMN `aliases` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `studio_materials` ADD COLUMN `description` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `studio_materials` ADD COLUMN `boundOutfitIds` TEXT NOT NULL DEFAULT '[]'")
            db.execSQL("ALTER TABLE `studio_materials` ADD COLUMN `triggerMode` TEXT NOT NULL DEFAULT 'ALWAYS'")
            db.execSQL("ALTER TABLE `studio_materials` ADD COLUMN `enabled` INTEGER NOT NULL DEFAULT 1")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `studio_macro_rules` (
                    `id` TEXT NOT NULL,
                    `kind` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `description` TEXT NOT NULL,
                    `targetPartsJson` TEXT NOT NULL,
                    `sortOrder` INTEGER NOT NULL,
                    `builtin` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_studio_macro_rules_kind_name` ON `studio_macro_rules` (`kind`, `name`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_studio_macro_rules_kind_sortOrder` ON `studio_macro_rules` (`kind`, `sortOrder`)")
            db.execSQL("ALTER TABLE `studio_lexicon_entries` ADD COLUMN `aliases` TEXT NOT NULL DEFAULT ''")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `studio_prompt_channels` (
                    `id` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `kind` TEXT NOT NULL,
                    `triggerMode` TEXT NOT NULL,
                    `keywords` TEXT NOT NULL,
                    `scanDepth` INTEGER NOT NULL,
                    `position` INTEGER NOT NULL,
                    `depth` INTEGER NOT NULL,
                    `role` INTEGER NOT NULL,
                    `sortOrder` INTEGER NOT NULL,
                    `content` TEXT NOT NULL,
                    `enabled` INTEGER NOT NULL,
                    `builtin` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_studio_prompt_channels_kind` ON `studio_prompt_channels` (`kind`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_studio_prompt_channels_enabled` ON `studio_prompt_channels` (`enabled`)")
        }
    }

    /**
     * 素材库与按需词库。两者都是新增表，不触碰提示词、插图、阅读进度或人物音色；
     * 卸载词库只会删掉该分片的标签，不影响任何已保存的提示词文本。
     */
    val Migration37To38 = object : Migration(37, 38) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `studio_materials` (
                    `id` TEXT NOT NULL,
                    `bookId` INTEGER,
                    `name` TEXT NOT NULL,
                    `category` TEXT NOT NULL,
                    `positive` TEXT NOT NULL,
                    `negative` TEXT NOT NULL,
                    `notes` TEXT NOT NULL,
                    `tags` TEXT NOT NULL,
                    `referenceIds` TEXT NOT NULL,
                    `favorite` INTEGER NOT NULL,
                    `useCount` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_studio_materials_bookId_updatedAt` ON `studio_materials` (`bookId`, `updatedAt`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_studio_materials_category` ON `studio_materials` (`category`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `studio_lexicon_packs` (
                    `id` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `category` TEXT NOT NULL,
                    `sourceName` TEXT NOT NULL,
                    `entryCount` INTEGER NOT NULL,
                    `enabled` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_studio_lexicon_packs_name` ON `studio_lexicon_packs` (`name`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_studio_lexicon_packs_enabled` ON `studio_lexicon_packs` (`enabled`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `studio_lexicon_entries` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `packId` TEXT NOT NULL,
                    `tag` TEXT NOT NULL,
                    `label` TEXT NOT NULL,
                    `category` TEXT NOT NULL,
                    `weight` INTEGER NOT NULL,
                    FOREIGN KEY(`packId`) REFERENCES `studio_lexicon_packs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_studio_lexicon_entries_packId` ON `studio_lexicon_entries` (`packId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_studio_lexicon_entries_tag` ON `studio_lexicon_entries` (`tag`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_studio_lexicon_entries_label` ON `studio_lexicon_entries` (`label`)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_studio_lexicon_entries_packId_tag` ON `studio_lexicon_entries` (`packId`, `tag`)")
        }
    }

    /** 生图工作台的收藏标记；只给 illustrations 增加一列，已有插图默认未收藏。 */
    val Migration36To37 = object : Migration(36, 37) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `illustrations` ADD COLUMN `favorite` INTEGER NOT NULL DEFAULT 0")
        }
    }

    /**
     * 提示词库、章节理解、插画候选、场景资料与人物稳定身份层。全部为新增表，
     * 不触碰既有表，升级后旧书、阅读进度和有声书音色原样保留。
     */
    val Migration35To36 = object : Migration(35, 36) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `image_prompts` (
                    `id` TEXT NOT NULL,
                    `bookId` INTEGER,
                    `title` TEXT NOT NULL,
                    `positive` TEXT NOT NULL,
                    `negative` TEXT NOT NULL,
                    `kind` TEXT NOT NULL,
                    `sourceText` TEXT NOT NULL,
                    `stylePresetId` TEXT NOT NULL,
                    `recipeJson` TEXT NOT NULL,
                    `imagePath` TEXT NOT NULL,
                    `useCount` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_image_prompts_bookId_updatedAt` ON `image_prompts` (`bookId`, `updatedAt`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_image_prompts_kind` ON `image_prompts` (`kind`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `chapter_analyses` (
                    `bookId` INTEGER NOT NULL,
                    `chapterIndex` INTEGER NOT NULL,
                    `sourceRevision` TEXT NOT NULL,
                    `sourceHash` TEXT NOT NULL,
                    `scopeEnd` INTEGER NOT NULL,
                    `modelKey` TEXT NOT NULL,
                    `modelLabel` TEXT NOT NULL,
                    `promptVersion` INTEGER NOT NULL,
                    `status` TEXT NOT NULL,
                    `contentJson` TEXT NOT NULL,
                    `editedAt` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`bookId`, `chapterIndex`),
                    FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_chapter_analyses_bookId` ON `chapter_analyses` (`bookId`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `illustration_candidates` (
                    `id` TEXT NOT NULL,
                    `bookId` INTEGER NOT NULL,
                    `chapterIndex` INTEGER NOT NULL,
                    `startCharOffset` INTEGER NOT NULL,
                    `endCharOffset` INTEGER NOT NULL,
                    `sourceText` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `description` TEXT NOT NULL,
                    `prompt` TEXT NOT NULL,
                    `negative` TEXT NOT NULL,
                    `castKeys` TEXT NOT NULL,
                    `sceneName` TEXT NOT NULL,
                    `status` TEXT NOT NULL,
                    `illustrationId` INTEGER,
                    `error` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_illustration_candidates_bookId_chapterIndex` ON `illustration_candidates` (`bookId`, `chapterIndex`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_illustration_candidates_bookId_status` ON `illustration_candidates` (`bookId`, `status`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `scene_profiles` (
                    `id` TEXT NOT NULL,
                    `bookId` INTEGER NOT NULL,
                    `name` TEXT NOT NULL,
                    `description` TEXT NOT NULL,
                    `styleJson` TEXT NOT NULL,
                    `referenceIds` TEXT NOT NULL,
                    `chapterIndex` INTEGER,
                    `notes` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_scene_profiles_bookId_name` ON `scene_profiles` (`bookId`, `name`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `character_profiles` (
                    `id` TEXT NOT NULL,
                    `bookId` INTEGER NOT NULL,
                    `characterKey` TEXT NOT NULL,
                    `displayName` TEXT NOT NULL,
                    `aliases` TEXT NOT NULL,
                    `notes` TEXT NOT NULL,
                    `hair` TEXT NOT NULL,
                    `clothing` TEXT NOT NULL,
                    `body` TEXT NOT NULL,
                    `mergedInto` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_character_profiles_bookId_characterKey` ON `character_profiles` (`bookId`, `characterKey`)")
        }
    }


    val Migration1To2: Migration = DatabaseMigrationsLegacy.Migration1To2
    val Migration2To3: Migration = DatabaseMigrationsLegacy.Migration2To3
    val Migration3To4: Migration = DatabaseMigrationsLegacy.Migration3To4
    val Migration4To5: Migration = DatabaseMigrationsLegacy.Migration4To5
    val Migration5To6: Migration = DatabaseMigrationsLegacy.Migration5To6
    val Migration6To7: Migration = DatabaseMigrationsLegacy.Migration6To7
    val Migration7To8: Migration = DatabaseMigrationsLegacy.Migration7To8
    val Migration8To9: Migration = DatabaseMigrationsLegacy.Migration8To9
    val Migration9To10: Migration = DatabaseMigrationsLegacy.Migration9To10
    val Migration10To11: Migration = DatabaseMigrationsLegacy.Migration10To11
    val Migration11To12: Migration = DatabaseMigrationsLegacy.Migration11To12
    val Migration12To13: Migration = DatabaseMigrationsLegacy.Migration12To13
    val Migration13To14: Migration = DatabaseMigrationsLegacy.Migration13To14
    val Migration14To15: Migration = DatabaseMigrationsLegacy.Migration14To15

    /**
     * 书架阅读状态与置顶：进度只能推导「未读/在读/已读完」，读完回顾旧章会掉回在读，
     * 所以给一列手动标记（null = 仍按进度推导），「搁置」只存在于手动标记里。
     */
    val Migration15To16 = object : Migration(15, 16) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `books` ADD COLUMN `manualReadState` TEXT DEFAULT NULL")
            db.execSQL("ALTER TABLE `books` ADD COLUMN `pinnedAt` INTEGER NOT NULL DEFAULT 0")
        }
    }

    /**
     * 记忆 2.0 与伴读外观 v17 一次建齐（沿用 v15 的「列先行、UI 后接」经验，省掉后续两轮迁移）：
     * - conversations：会话滚动摘要与它的水位，补「出窗口但未固化」的上下文裂缝
     * - personas：常驻用户画像、每角色记忆开关、聊天外观（单 JSON 列，同 worldBookJson 先例）
     * - messages：发送时的用户面具，固化时据此区分本人记忆与面具内经历
     */
    val Migration16To17 = object : Migration(16, 17) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE `conversations` ADD COLUMN `rollingSummary` TEXT NOT NULL DEFAULT ''"
            )
            db.execSQL(
                "ALTER TABLE `conversations` " +
                    "ADD COLUMN `summarizedThroughMessageId` INTEGER NOT NULL DEFAULT 0"
            )
            db.execSQL("ALTER TABLE `personas` ADD COLUMN `userProfile` TEXT NOT NULL DEFAULT ''")
            db.execSQL(
                "ALTER TABLE `personas` ADD COLUMN `memoryEnabled` INTEGER NOT NULL DEFAULT 1"
            )
            db.execSQL(
                "ALTER TABLE `personas` ADD COLUMN `chatAppearanceJson` TEXT NOT NULL DEFAULT '{}'"
            )
            db.execSQL("ALTER TABLE `messages` ADD COLUMN `maskId` INTEGER NOT NULL DEFAULT 0")
        }
    }

    /** 书架分组与规范化标签；旧 books.tags 保留，供旧版回退。 */
    val Migration17To18 = object : Migration(17, 18) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `shelf_groups` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `name` TEXT NOT NULL,
                    `parentId` INTEGER,
                    `sortOrder` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_shelf_groups_parentId_name` " +
                    "ON `shelf_groups` (`parentId`, `name`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_shelf_groups_parentId` " +
                    "ON `shelf_groups` (`parentId`)"
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `book_tags` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `name` TEXT NOT NULL,
                    `colorTag` TEXT NOT NULL,
                    `groupName` TEXT NOT NULL,
                    `sortOrder` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_book_tags_name` ON `book_tags` (`name`)"
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `book_tag_refs` (
                    `bookId` INTEGER NOT NULL,
                    `tagId` INTEGER NOT NULL,
                    PRIMARY KEY(`bookId`, `tagId`),
                    FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                    FOREIGN KEY(`tagId`) REFERENCES `book_tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_book_tag_refs_tagId` ON `book_tag_refs` (`tagId`)"
            )
            db.execSQL("ALTER TABLE `books` ADD COLUMN `groupId` INTEGER DEFAULT NULL")

            val createdAt = System.currentTimeMillis()
            db.query("SELECT `id`, `tags` FROM `books` WHERE `tags` <> ''").use { cursor ->
                while (cursor.moveToNext()) {
                    val bookId = cursor.getLong(0)
                    ShelfTagBackfill.parse(cursor.getString(1)).forEach { name ->
                        db.execSQL(
                            "INSERT OR IGNORE INTO `book_tags` " +
                                "(`name`, `colorTag`, `groupName`, `sortOrder`, `createdAt`) " +
                                "VALUES (?, ?, '', 0, ?)",
                            arrayOf<Any>(name, ShelfTagBackfill.colorFor(name), createdAt)
                        )
                        db.query(
                            "SELECT `id` FROM `book_tags` WHERE `name` = ? LIMIT 1",
                            arrayOf(name)
                        ).use { tagCursor ->
                            if (tagCursor.moveToFirst()) {
                                db.execSQL(
                                    "INSERT OR IGNORE INTO `book_tag_refs` (`bookId`, `tagId`) VALUES (?, ?)",
                                    arrayOf(bookId, tagCursor.getLong(0))
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    /** 听书音色库与 AI 有声书三表一次建齐，S3 不再新增迁移。 */
    val Migration18To19 = object : Migration(18, 19) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `tts_voices` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `voiceId` TEXT NOT NULL,
                    `displayName` TEXT NOT NULL,
                    `tags` TEXT NOT NULL,
                    `gender` TEXT NOT NULL,
                    `providerHint` TEXT NOT NULL,
                    `extraJson` TEXT NOT NULL,
                    `pinned` INTEGER NOT NULL,
                    `sortOrder` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_tts_voices_providerHint_voiceId` " +
                    "ON `tts_voices` (`providerHint`, `voiceId`)"
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `audiobook_roles` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `bookId` INTEGER NOT NULL,
                    `name` TEXT NOT NULL,
                    `aliases` TEXT NOT NULL,
                    `kind` TEXT NOT NULL,
                    `gender` TEXT NOT NULL,
                    `engine` TEXT NOT NULL,
                    `voiceId` TEXT NOT NULL,
                    `extraJson` TEXT NOT NULL,
                    `color` TEXT NOT NULL,
                    `sortOrder` INTEGER NOT NULL,
                    `source` TEXT NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_audiobook_roles_bookId` " +
                    "ON `audiobook_roles` (`bookId`)"
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `audiobook_segments` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `bookId` INTEGER NOT NULL,
                    `chapterIndex` INTEGER NOT NULL,
                    `startCharOffset` INTEGER NOT NULL,
                    `endCharOffset` INTEGER NOT NULL,
                    `roleId` INTEGER,
                    `emotion` TEXT,
                    `instruction` TEXT,
                    `audioPath` TEXT,
                    `audioMillis` INTEGER NOT NULL,
                    `revision` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_audiobook_segments_bookId_chapterIndex_startCharOffset` " +
                    "ON `audiobook_segments` (`bookId`, `chapterIndex`, `startCharOffset`)"
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `audiobook_chapters` (
                    `bookId` INTEGER NOT NULL,
                    `chapterIndex` INTEGER NOT NULL,
                    `state` TEXT NOT NULL,
                    `scriptedAt` INTEGER NOT NULL,
                    `confirmedAt` INTEGER NOT NULL,
                    `synthesizedAt` INTEGER NOT NULL,
                    `segmentCount` INTEGER NOT NULL,
                    `readySegmentCount` INTEGER NOT NULL,
                    `totalMillis` INTEGER NOT NULL,
                    PRIMARY KEY(`bookId`, `chapterIndex`)
                )
                """.trimIndent()
            )
        }
    }

    /**
     * 伴读三期五列一次加齐（批次二/三才用到的列也在此落地，只跑一次 MigrationTest）：
     * 思维链、角色音色与情绪、批注与讨论回复的媒体清单。
     */
    val Migration19To20 = object : Migration(19, 20) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // 思维链可空：不支持 reasoning 的模型这一列恒为 NULL，界面据此整条不出现。
            db.execSQL("ALTER TABLE `messages` ADD COLUMN `reasoningContent` TEXT")
            db.execSQL("ALTER TABLE `personas` ADD COLUMN `voiceId` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `personas` ADD COLUMN `voiceEmotion` TEXT NOT NULL DEFAULT ''")
            db.execSQL(
                "ALTER TABLE `annotations` ADD COLUMN `mediaJson` TEXT NOT NULL DEFAULT '{}'"
            )
            db.execSQL(
                "ALTER TABLE `annotation_replies` ADD COLUMN `mediaJson` TEXT NOT NULL DEFAULT '{}'"
            )
        }
    }

    /** Preserves the EPUB navigation tree independently from the linear reading-order chapters. */
    val Migration20To21 = object : Migration(20, 21) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `book_toc_entries` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `bookId` INTEGER NOT NULL,
                    `orderIndex` INTEGER NOT NULL,
                    `title` TEXT NOT NULL,
                    `href` TEXT NOT NULL,
                    `depth` INTEGER NOT NULL,
                    `parentOrderIndex` INTEGER,
                    `chapterIndex` INTEGER,
                    `hasChildren` INTEGER NOT NULL,
                    FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_book_toc_entries_bookId` " +
                    "ON `book_toc_entries` (`bookId`)"
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_book_toc_entries_bookId_orderIndex` " +
                    "ON `book_toc_entries` (`bookId`, `orderIndex`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_book_toc_entries_bookId_chapterIndex` " +
                    "ON `book_toc_entries` (`bookId`, `chapterIndex`)"
            )
        }
    }

    /** Adds monotonic reading watermarks and provenance for AI-generated persisted content. */
    val Migration21To22 = object : Migration(21, 22) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `books` ADD COLUMN `maxReachedChapterIndex` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `books` ADD COLUMN `maxReachedCharOffset` INTEGER NOT NULL DEFAULT 0")
            db.execSQL(
                "UPDATE `books` SET `maxReachedChapterIndex` = `lastReadChapterIndex`, " +
                    "`maxReachedCharOffset` = `lastReadCharOffset`"
            )
            db.execSQL("ALTER TABLE `messages` ADD COLUMN `sourceScopeChapterIndex` INTEGER NOT NULL DEFAULT -1")
            db.execSQL("ALTER TABLE `messages` ADD COLUMN `sourceScopeCharOffset` INTEGER NOT NULL DEFAULT -1")
            db.execSQL("ALTER TABLE `annotations` ADD COLUMN `sourceScopeChapterIndex` INTEGER")
            db.execSQL("ALTER TABLE `annotations` ADD COLUMN `sourceScopeCharOffset` INTEGER")
            db.execSQL("ALTER TABLE `notes` ADD COLUMN `sourceScopeChapterIndex` INTEGER")
            db.execSQL("ALTER TABLE `notes` ADD COLUMN `sourceScopeCharOffset` INTEGER")
        }
    }

    val Migration22To23 = object : Migration(22, 23) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `book_collections` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `name` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL("ALTER TABLE `books` ADD COLUMN `collectionId` INTEGER DEFAULT NULL")
            db.execSQL("ALTER TABLE `books` ADD COLUMN `collectionOrder` INTEGER NOT NULL DEFAULT 0")
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_books_collectionId` ON `books` (`collectionId`)"
            )
            db.execSQL("ALTER TABLE `annotations` ADD COLUMN `textAnchorJson` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `illustrations` ADD COLUMN `textAnchorJson` TEXT NOT NULL DEFAULT ''")
        }
    }

    /** 自动读完必须基于真实书末信号，不能因为停在最后一章就误标。 */
    val Migration23To24 = object : Migration(23, 24) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `books` ADD COLUMN `reachedEnd` INTEGER NOT NULL DEFAULT 0")
        }
    }

    val Migration25To26 = object : Migration(25, 26) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `books` ADD COLUMN `removedAt` INTEGER NOT NULL DEFAULT 0")
        }
    }

    val Migration26To27 = object : Migration(26, 27) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `conversations` ADD COLUMN `bookScopesJson` TEXT NOT NULL DEFAULT '[]'")
            db.execSQL("ALTER TABLE `messages` ADD COLUMN `sourceBookIdsJson` TEXT")
        }
    }

    val Migration27To28 = object : Migration(27, 28) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS `chapter_knowledge` (
                    `bookId` INTEGER NOT NULL,
                    `chapterIndex` INTEGER NOT NULL,
                    `sourceRevision` TEXT NOT NULL,
                    `sourceEnd` INTEGER NOT NULL,
                    `sourceHash` TEXT NOT NULL,
                    `modelKey` TEXT NOT NULL,
                    `modelLabel` TEXT NOT NULL,
                    `promptVersion` INTEGER NOT NULL,
                    `contentJson` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    PRIMARY KEY(`bookId`, `chapterIndex`),
                    FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
            """.trimIndent())
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_chapter_knowledge_bookId` ON `chapter_knowledge` (`bookId`)")
        }
    }

    /** 人物档案：逐人落库的断点与缓存，删书级联清理。 */
    val Migration34To35 = object : Migration(34, 35) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS `book_character_dossiers` (
                    `bookId` INTEGER NOT NULL,
                    `cacheKey` TEXT NOT NULL,
                    `identity` TEXT NOT NULL,
                    `sourceRevision` TEXT NOT NULL,
                    `contentJson` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    PRIMARY KEY(`bookId`, `cacheKey`),
                    FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
            """.trimIndent())
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_book_character_dossiers_bookId` ON `book_character_dossiers` (`bookId`)")
        }
    }

    /** 伴读互动回答：AI 消息保存界面状态，用户消息保存当时交给模型的界面状态摘要。 */
    val Migration33To34 = object : Migration(33, 34) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `messages` ADD COLUMN `uiStateJson` TEXT DEFAULT NULL")
            db.execSQL("ALTER TABLE `messages` ADD COLUMN `uiContextJson` TEXT DEFAULT NULL")
        }
    }

    /** 重复导入检测：书籍记下源文件指纹，旧书留空（EPUB 在下次导入同尺寸文件时补算）。 */
    val Migration32To33 = object : Migration(32, 33) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `books` ADD COLUMN `sourceSha256` TEXT DEFAULT NULL")
            db.execSQL("ALTER TABLE `books` ADD COLUMN `sourceByteSize` INTEGER DEFAULT NULL")
        }
    }

    val Migration31To32 = object : Migration(31, 32) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `illustrations` ADD COLUMN `recipeJson` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `illustrations` ADD COLUMN `castKeys` TEXT NOT NULL DEFAULT '[]'")
            db.execSQL("CREATE TABLE IF NOT EXISTS `book_image_styles` (`bookId` INTEGER NOT NULL PRIMARY KEY, `specJson` TEXT NOT NULL, FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `image_style_templates` (`id` TEXT NOT NULL PRIMARY KEY, `name` TEXT NOT NULL, `specJson` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `character_looks` (`id` TEXT NOT NULL PRIMARY KEY, `bookId` INTEGER NOT NULL, `characterKey` TEXT NOT NULL, `sinceChapter` INTEGER NOT NULL, `specJson` TEXT NOT NULL, FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_character_looks_bookId_characterKey_sinceChapter` ON `character_looks` (`bookId`, `characterKey`, `sinceChapter`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `illustration_queue` (`id` TEXT NOT NULL PRIMARY KEY, `bookId` INTEGER NOT NULL, `chapterIndex` INTEGER NOT NULL, `sourceText` TEXT NOT NULL, `recipeJson` TEXT NOT NULL, `status` TEXT NOT NULL, `illustrationId` INTEGER, `error` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_illustration_queue_bookId` ON `illustration_queue` (`bookId`)")
        }
    }

    val Migration30To31 = object : Migration(30, 31) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `messages` ADD COLUMN `inputTokens` INTEGER")
            db.execSQL("ALTER TABLE `messages` ADD COLUMN `outputTokens` INTEGER")
            db.execSQL("ALTER TABLE `messages` ADD COLUMN `generationTimeMs` INTEGER")
        }
    }

    val Migration29To30 = object : Migration(29, 30) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS `reading_hourly` (
                    `bookId` INTEGER NOT NULL, `epochDay` INTEGER NOT NULL,
                    `hour` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL,
                    PRIMARY KEY(`bookId`, `epochDay`, `hour`),
                    FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
            """.trimIndent())
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_reading_hourly_bookId` ON `reading_hourly` (`bookId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_reading_hourly_epochDay` ON `reading_hourly` (`epochDay`)")
        }
    }

    val Migration28To29 = object : Migration(28, 29) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS `book_character_guides` (
                    `bookId` INTEGER NOT NULL, `generationId` TEXT NOT NULL, `sourceRevision` TEXT NOT NULL,
                    `modelKey` TEXT NOT NULL, `modelLabel` TEXT NOT NULL, `promptVersion` INTEGER NOT NULL,
                    `contentJson` TEXT NOT NULL, `createdAt` INTEGER NOT NULL,
                    PRIMARY KEY(`bookId`), FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
            """.trimIndent())
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS `book_character_parts` (
                    `bookId` INTEGER NOT NULL, `chapterIndex` INTEGER NOT NULL, `start` INTEGER NOT NULL, `end` INTEGER NOT NULL,
                    `generationId` TEXT NOT NULL, `sourceRevision` TEXT NOT NULL, `sourceHash` TEXT NOT NULL,
                    `modelKey` TEXT NOT NULL, `promptVersion` INTEGER NOT NULL, `contentJson` TEXT NOT NULL, `createdAt` INTEGER NOT NULL,
                    PRIMARY KEY(`bookId`, `chapterIndex`, `start`), FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
            """.trimIndent())
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_book_character_parts_bookId` ON `book_character_parts` (`bookId`)")
        }
    }

    val Migration24To25 = object : Migration(24, 25) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `messages` ADD COLUMN `clientRoundId` TEXT")
            db.execSQL("ALTER TABLE `annotations` ADD COLUMN `proactiveJobId` INTEGER")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_annotations_createdAt_proactiveJobId` ON `annotations` (`createdAt`, `proactiveJobId`)")
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS `proactive_annotation_jobs` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `bookId` INTEGER NOT NULL,
                    `chapterIndex` INTEGER NOT NULL,
                    `personaId` INTEGER NOT NULL,
                    `sourceRevision` TEXT NOT NULL,
                    `status` TEXT NOT NULL,
                    `attempts` INTEGER NOT NULL,
                    `doneParagraphEnds` TEXT NOT NULL,
                    `failureReason` TEXT,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL
                )
            """.trimIndent())
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_proactive_annotation_jobs_bookId_chapterIndex_personaId_sourceRevision` ON `proactive_annotation_jobs` (`bookId`, `chapterIndex`, `personaId`, `sourceRevision`)")
        }
    }
}
