package com.mozhi.reader.core.library

import androidx.room.withTransaction
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.dao.AudiobookDao
import com.mozhi.reader.core.database.dao.TtsVoiceDao
import com.mozhi.reader.core.database.entity.AudiobookChapterEntity
import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.database.entity.AudiobookSegmentEntity
import com.mozhi.reader.core.novel.NovelCastMarks
import com.mozhi.reader.core.novel.NovelCastMark
import com.mozhi.reader.core.novel.NovelMarkResult
import com.mozhi.reader.core.speech.TapVoiceRoleNames
import javax.inject.Inject
import javax.inject.Singleton

enum class AudiobookChapterState { NONE, SCRIPTED, CONFIRMED, SYNTHESIZING, READY, STALE }
enum class AudiobookRoleKind { NARRATOR, CHARACTER }
enum class AudiobookEngine { SYSTEM, AI }

@Singleton
class AudiobookRepository @Inject constructor(
    private val database: MoReadDatabase,
    private val dao: AudiobookDao,
    private val ttsVoiceDao: TtsVoiceDao
) {
    fun observeRoles(bookId: Long) = dao.observeRoles(bookId)
    fun observeSegments(bookId: Long, chapterIndex: Int) = dao.observeSegments(bookId, chapterIndex)
    fun observeChapters(bookId: Long) = dao.observeChapters(bookId)
    fun observeVoices() = ttsVoiceDao.observeVoices()

    suspend fun getRoles(bookId: Long) = dao.getRoles(bookId)
    suspend fun getSegments(bookId: Long, chapterIndex: Int) = dao.getSegments(bookId, chapterIndex)
    suspend fun getChapter(bookId: Long, chapterIndex: Int) = dao.getChapter(bookId, chapterIndex)
    suspend fun getChapters(bookId: Long) = dao.getChapters(bookId)
    suspend fun readyChapterCount(bookId: Long) = dao.readyChapterCount(bookId)

    suspend fun replaceRoles(
        bookId: Long,
        roles: List<AudiobookRoleEntity>,
        overwriteUserMetadata: Boolean = false,
        /** 人物档案作为权威名册时，清掉已不在名册里的规则/AI 角色，保留用户手动角色。 */
        pruneMissingCharacters: Boolean = false
    ) {
        database.withTransaction {
            val existing = dao.getRoles(bookId).toMutableList()
            val beforeSync = existing.toList()
            val matchedRoleIds = mutableSetOf<Long>()
            roles.forEach { proposed ->
                val aliases = (proposed.aliases.split(',', '，') + proposed.name).map(String::trim).filter(String::isNotBlank).toSet()
                val explicitMatches = existing.filter { old ->
                    old.id !in matchedRoleIds && (
                        (old.kind == AudiobookRoleKind.NARRATOR.name && proposed.kind == old.kind) ||
                            (old.kind != AudiobookRoleKind.NARRATOR.name &&
                                proposed.kind != AudiobookRoleKind.NARRATOR.name &&
                                (old.aliases.split(',', '，') + old.name).any { it.trim() in aliases })
                    )
                }
                // A dossier sync is authoritative. Old rule/AI names can be badly romanized,
                // so when an explicit name match is absent, align the remaining character
                // entries by their roster order without touching stable ids or casting.
                val orderMatch = if (overwriteUserMetadata && explicitMatches.isEmpty() &&
                    proposed.kind != AudiobookRoleKind.NARRATOR.name
                ) {
                    existing.filter {
                        it.id !in matchedRoleIds &&
                            it.kind != AudiobookRoleKind.NARRATOR.name &&
                            it.source in DERIVED_ROLE_SOURCES
                    }.minByOrNull { kotlin.math.abs(it.sortOrder - proposed.sortOrder) }
                } else {
                    null
                }
                val matches = explicitMatches.ifEmpty { listOfNotNull(orderMatch) }
                if (matches.isEmpty()) {
                    val id = dao.upsertRoles(listOf(proposed.copy(id = 0))).single()
                    existing += proposed.copy(id = id)
                } else if (matches.size == 1) {
                    val old = matches.single()
                    matchedRoleIds += old.id
                    // Preserve stable role IDs, casting, manual corrections and all existing scripts.
                    // Character dossiers are an explicit, authoritative sync: their names and
                    // aliases replace an earlier low-confidence guess without touching casting.
                    if (overwriteUserMetadata) {
                        val updated = old.copy(
                            name = proposed.name.trim().ifBlank { old.name },
                            aliases = (proposed.aliases.split(',', '，') + proposed.name)
                                .map(String::trim)
                                .filter { it.isNotBlank() && it != proposed.name.trim() }
                                .distinct()
                                .joinToString(","),
                            gender = proposed.gender.takeUnless { it == "UNSPECIFIED" } ?: old.gender,
                            extraJson = proposed.extraJson.ifBlank { old.extraJson }
                        )
                        dao.updateRole(updated)
                        existing[existing.indexOf(old)] = updated
                    } else if (old.source != "USER") {
                        val updated = old.copy(
                            aliases = (old.aliases.split(',', '，') + proposed.aliases.split(',', '，') + proposed.name)
                                .map(String::trim).filter { it.isNotBlank() && it != old.name }.distinct().joinToString(","),
                            gender = proposed.gender.takeUnless { it == "UNSPECIFIED" } ?: old.gender,
                            extraJson = proposed.extraJson.ifBlank { old.extraJson }
                        )
                        dao.updateRole(updated)
                        existing[existing.indexOf(old)] = updated
                    }
                }
            }
            if (pruneMissingCharacters && overwriteUserMetadata && roles.any {
                    it.kind != AudiobookRoleKind.NARRATOR.name
                }) {
                beforeSync.asSequence()
                    .filter {
                        it.id !in matchedRoleIds &&
                            it.kind != AudiobookRoleKind.NARRATOR.name &&
                            it.source in DERIVED_ROLE_SOURCES
                    }
                    .forEach { stale ->
                        dao.clearRoleReferences(stale.id)
                        dao.deleteRole(stale.id)
                    }
            }
        }
    }

    suspend fun updateRole(role: AudiobookRoleEntity) {
        database.withTransaction {
            dao.clearAudioForRole(role.id)
            dao.invalidateAudioForRole(role.bookId, role.id)
            dao.updateRole(role.copy(source = "USER"))
        }
    }

    suspend fun updateCasting(roles: List<AudiobookRoleEntity>) {
        database.withTransaction {
            roles.forEach { proposed ->
                val current = dao.getRolesForId(proposed.id) ?: return@forEach
                if (current.bookId != proposed.bookId) return@forEach
                if (current.engine == proposed.engine && current.voiceId == proposed.voiceId) return@forEach
                dao.clearAudioForRole(current.id)
                dao.invalidateAudioForRole(current.bookId, current.id)
                dao.updateRole(current.copy(engine = proposed.engine, voiceId = proposed.voiceId, source = "USER"))
            }
        }
    }

    /** Character links are metadata only; keep existing segment audio and chapter readiness. */
    suspend fun bindRoleToCharacter(bookId: Long, roleId: Long?, characterKey: String) {
        require(characterKey.isNotBlank())
        database.withTransaction {
            if (roleId == null) {
                dao.clearCharacterBinding(bookId, characterKey, exceptRoleId = -1L)
                return@withTransaction
            }
            val role = dao.getRolesForId(roleId) ?: return@withTransaction
            require(role.bookId == bookId && role.kind == AudiobookRoleKind.CHARACTER.name)
            dao.clearCharacterBinding(bookId, characterKey, roleId)
            dao.bindRoleToCharacter(bookId, roleId, characterKey)
        }
    }

    suspend fun addRole(role: AudiobookRoleEntity): AudiobookRoleEntity {
        val id = dao.upsertRoles(listOf(role.copy(id = 0, source = "USER"))).single()
        return role.copy(id = id, source = "USER")
    }

    /**
     * 章节整理后把新出现的人物并进有声书角色名册（移植自 CicaTavern 的 withCast，AGPL-3.0）：
     * 按名字与别称命中已有角色就跳过（不覆盖用户挑好的音色），没有的才补一条。
     * 没有长相描述的角色不建档（画不出立绘，配音也认不出人）。
     */
    suspend fun mergeMissingRoles(
        bookId: Long,
        candidates: List<NovelCastMark>,
        activeProviderName: String? = null
    ): List<Long> {
        if (candidates.isEmpty()) return emptyList()
        return database.withTransaction {
            val existing = dao.getRoles(bookId).toMutableList()
            val added = mutableListOf<Long>()
            var order = existing.count { it.kind == AudiobookRoleKind.CHARACTER.name }
            val canonicalCandidates = NovelCastMarks.canonical(
                NovelMarkResult(emptyMap(), emptyList(), candidates, null)
            )
            val resolvedProvider = activeProviderName ?: com.mozhi.reader.core.speech.ActiveAiProvider.current
            for (person in canonicalCandidates) {
                if (person.looks.isBlank()) continue
                val candidateNames = (listOf(person.name) + person.aliases.split(',', '，', ';', '；'))
                    .map(String::trim).filter(String::isNotEmpty)
                val matched = existing.any { role ->
                    role.kind == AudiobookRoleKind.CHARACTER.name &&
                        candidateNames.any { TapVoiceRoleNames.matches(role.name, role.aliases, it) }
                }
                if (matched) continue
                val voicePool = com.mozhi.reader.core.speech.filterVoicesForProvider(
                    ttsVoiceDao.getVoices(),
                    resolvedProvider
                )
                val usedVoiceIds = existing.mapNotNull { it.voiceId.takeIf(String::isNotBlank) }.toSet()
                val explicitVoiceId = person.pick.substringAfter(':', "")
                val provider = person.pick.substringBefore(':', "")
                val draftRole = AudiobookRoleEntity(
                    bookId = bookId,
                    name = person.name,
                    aliases = person.aliases,
                    kind = AudiobookRoleKind.CHARACTER.name,
                    gender = when (person.kind) {
                        "girl" -> "FEMALE"
                        "boy" -> "MALE"
                        else -> "UNSPECIFIED"
                    },
                    extraJson = person.looks,
                    engine = if (provider == AudiobookEngine.SYSTEM.name) AudiobookEngine.SYSTEM.name else AudiobookEngine.AI.name,
                    voiceId = explicitVoiceId,
                    color = "#5C6BC0",
                    sortOrder = order++,
                    source = "AI"
                )
                val autoVoiceId = if (explicitVoiceId.isBlank() && draftRole.engine == AudiobookEngine.AI.name) {
                    com.mozhi.reader.core.speech.VoicePoolAllocator.allocate(draftRole, voicePool, usedVoiceIds)
                        ?.voiceId.orEmpty()
                } else {
                    explicitVoiceId
                }
                val entity = draftRole.copy(voiceId = autoVoiceId, extraJson = "")
                val id = dao.upsertRoles(listOf(entity)).single()
                existing += entity.copy(id = id)
                added += id
            }
            added
        }
    }

    /**
     * 点句换音色时把选择记到本书角色上，而不是只影响这一次朗读：
     * 已有该人物就改它的配音，没有就补一条，下次点句或下次做有声书都能直接沿用。
     */
    suspend fun rememberTapVoice(
        bookId: Long,
        speaker: String?,
        engine: AudiobookEngine,
        voiceId: String
    ): Long {
        val name = speaker?.trim().orEmpty().ifBlank { TapVoiceRoleNames.NARRATOR }
        val kind = if (name == TapVoiceRoleNames.NARRATOR) {
            AudiobookRoleKind.NARRATOR
        } else {
            AudiobookRoleKind.CHARACTER
        }
        val existing = dao.getRoles(bookId)
        val matched = existing.firstOrNull { role ->
            role.kind == kind.name && TapVoiceRoleNames.matches(role.name, role.aliases, name)
        }
        if (matched != null) {
            updateCasting(listOf(matched.copy(engine = engine.name, voiceId = voiceId)))
            return matched.id
        }
        val created = addRole(
            AudiobookRoleEntity(
                bookId = bookId,
                name = name,
                kind = kind.name,
                engine = engine.name,
                voiceId = voiceId,
                color = if (kind == AudiobookRoleKind.NARRATOR) "#607D8B" else "#5C6BC0",
                sortOrder = if (kind == AudiobookRoleKind.NARRATOR) 0 else existing.count { it.kind == kind.name },
                source = "USER"
            )
        )
        return created.id
    }

    suspend fun deleteRole(roleId: Long) {
        database.withTransaction {
            val role = dao.getRolesForId(roleId)
            if (role != null) dao.invalidateAudioForRole(role.bookId, roleId)
            dao.clearRoleReferences(roleId)
            dao.deleteRole(roleId)
        }
    }

    private companion object {
        /**
         * 只有由识别器自动产生的角色可被权威人物名册清理。用户手加、或改过音色后标成 USER
         * 的角色永远保留，避免同步一次就丢掉人工整理结果。
         */
        val DERIVED_ROLE_SOURCES = setOf("AI", "RULE")
    }

    suspend fun applyEnginePolicy(bookId: Long, policy: AudiobookEnginePolicy) {
        if (policy == AudiobookEnginePolicy.CUSTOM) return
        database.withTransaction {
            dao.getRoles(bookId).forEach { role ->
                val engine = policy.engineFor(role.kind).name
                if (engine != role.engine) {
                    dao.clearAudioForRole(role.id)
                    dao.invalidateAudioForRole(bookId, role.id)
                    dao.updateRole(role.copy(engine = engine, voiceId = "", source = "USER"))
                }
            }
        }
    }

    suspend fun replaceScript(
        bookId: Long,
        chapterIndex: Int,
        revision: Int,
        segments: List<AudiobookSegmentEntity>
    ) {
        database.withTransaction {
            dao.deleteSegments(bookId, chapterIndex)
            if (segments.isNotEmpty()) dao.upsertSegments(segments)
            dao.upsertChapter(
                AudiobookChapterEntity(
                    bookId = bookId,
                    chapterIndex = chapterIndex,
                    state = AudiobookChapterState.SCRIPTED.name,
                    scriptedAt = System.currentTimeMillis(),
                    segmentCount = segments.size,
                    readySegmentCount = 0,
                    totalMillis = 0
                )
            )
        }
    }

    suspend fun confirmScript(bookId: Long, chapterIndex: Int) {
        val current = dao.getChapter(bookId, chapterIndex) ?: return
        dao.upsertChapter(
            current.copy(
                state = AudiobookChapterState.CONFIRMED.name,
                confirmedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun updateSegment(segment: AudiobookSegmentEntity) {
        database.withTransaction {
            dao.updateSegment(segment)
            dao.markChapterScripted(segment.bookId, segment.chapterIndex)
        }
    }

    suspend fun updateProducedSegment(segment: AudiobookSegmentEntity) = dao.updateSegment(segment)
    suspend fun updateChapter(chapter: AudiobookChapterEntity) = dao.upsertChapter(chapter)
    suspend fun markStale(bookId: Long, chapterIndex: Int) = dao.markChapterStale(bookId, chapterIndex)
}

enum class AudiobookEnginePolicy {
    ALL_SYSTEM,
    NARRATOR_SYSTEM_CHARACTERS_AI,
    ALL_AI,
    CUSTOM;

    fun engineFor(roleKind: String): AudiobookEngine = when (this) {
        ALL_SYSTEM -> AudiobookEngine.SYSTEM
        NARRATOR_SYSTEM_CHARACTERS_AI -> if (roleKind == AudiobookRoleKind.NARRATOR.name) {
            AudiobookEngine.SYSTEM
        } else {
            AudiobookEngine.AI
        }
        ALL_AI -> AudiobookEngine.AI
        CUSTOM -> AudiobookEngine.AI
    }
}
