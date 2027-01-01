package com.mozhi.reader.ai.audiobook

import com.mozhi.reader.ai.agent.AgentEvent
import com.mozhi.reader.ai.agent.AgentLoop
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.client.AiJson
import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.database.entity.AudiobookSegmentEntity
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.datastore.ReaderSettingsRepository
import com.mozhi.reader.core.datastore.audiobookRevision
import com.mozhi.reader.core.library.AudiobookRepository
import com.mozhi.reader.core.library.AudiobookRoleKind
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.speech.ActiveNarrationStyle
import com.mozhi.reader.core.speech.NarrationStyle
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class AudiobookScriptResult(
    val segments: List<AudiobookSegmentEntity>,
    val usedAi: Boolean,
    val chapterTitle: String,
    val body: String,
    val unresolvedDialogueCount: Int = 0
)

@Singleton
class AudiobookScriptAgent @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val audiobookRepository: AudiobookRepository,
    private val readerSettingsRepository: ReaderSettingsRepository,
    private val roleExtractor: AudiobookRoleExtractor,
    private val agentLoop: AgentLoop,
    private val theaterSettingsStore: com.mozhi.reader.core.speech.TheaterSettingsStore
) {
    suspend fun generate(
        bookId: Long,
        chapterIndex: Int,
        useAi: Boolean
    ): AudiobookScriptResult {
        val theaterSettings = theaterSettingsStore.current()
        ActiveNarrationStyle.current = theaterSettings.narrationStyle
        com.mozhi.reader.core.speech.ActiveTheaterVoicePrefs.syncFrom(theaterSettings)
        val chapter = libraryRepository.getChapters(bookId)
            .firstOrNull { it.chapterIndex == chapterIndex }
            ?: error("章节不存在")
        val body = libraryRepository.readChapterText(bookId, chapter)
        val existingRoles = audiobookRepository.getRoles(bookId)
        if (useAi) {
            val discovered = roleExtractor.extract(bookId, useAi = true, chapterIndex = chapterIndex, existingRoles = existingRoles)
            audiobookRepository.replaceRoles(bookId, discovered.roles)
        }
        val roles = audiobookRepository.getRoles(bookId)
        require(roles.isNotEmpty()) { "请先确认角色与音色" }

        // 本地规则先锁定高置信显式说话人；AI 在保留整章顺序的原文中只处理剩余歧义对白。
        // 坐标始终由本地确定，模型只返回稳定 ID、角色和表达信息。
        val ruleSegments = DialogueRuleSegmenter.segment(body)
        val dialogueIndices = ruleSegments.indices
            .filter { ruleSegments[it].kind == AudiobookSegmentKind.DIALOGUE }
            .toSet()
        val narrator = roles.firstOrNull { it.kind == AudiobookRoleKind.NARRATOR.name }
            ?: roles.first()
        val characters = roles.filter { it.kind == AudiobookRoleKind.CHARACTER.name }
        val lockedRoles = dialogueIndices.mapNotNull { index ->
            val draft = ruleSegments[index]
            resolveExplicitAudiobookRole(characters, draft.roleName)
                ?.takeIf { draft.confidence >= LOCAL_LOCK_CONFIDENCE }
                ?.let { index to it }
        }.toMap()
        // 所有对白都进入 AI：高置信说话人保持锁定，但仍需生成情绪、语气与停顿。
        val targetIndices = dialogueIndices
        val aiAssignments = if (useAi && targetIndices.isNotEmpty() && characters.isNotEmpty()) {
            val previousChapterTail = previousChapterTail(bookId, chapterIndex)
            buildAudiobookAttributionBatches(
                body = body,
                segments = ruleSegments,
                targetIndices = targetIndices,
                lockedRoleNames = lockedRoles.mapValues { it.value.name }
            ).flatMap { batch ->
                val raw = runAgentBatch(
                    bookId = bookId,
                    chapterTitle = chapter.title,
                    previousChapterTail = previousChapterTail,
                    roles = roles,
                    batch = batch
                )
                val first = AudiobookScriptParser.parseAssignments(extractJsonPayload(raw), batch.targetIndices)
                val unresolved = batch.targetIndices.filter { index ->
                    index !in lockedRoles && first.none { it.segmentIndex == index && isReliableAudiobookAssignment(it) &&
                        resolveAudiobookRole(roles, it.roleName) != null }
                }.toSet()
                if (unresolved.isEmpty()) first else {
                    val review = runAgentBatch(bookId, chapter.title, previousChapterTail, roles,
                        batch.copy(targetIndices = unresolved), review = true)
                    val corrected = AudiobookScriptParser.parseAssignments(extractJsonPayload(review), unresolved)
                    first.filterNot { it.segmentIndex in unresolved } + corrected
                }
            }.distinctBy(ParsedAudiobookAssignment::segmentIndex)
        } else {
            emptyList()
        }
        val assignments = aiAssignments.associateBy(ParsedAudiobookAssignment::segmentIndex)
        val revision = audiobookRevision(
            body,
            readerSettingsRepository.settings.first().textReplacementRules
        )
        val entities = ruleSegments.mapIndexed { index, draft ->
            val performanceAssignment = assignments[index]
            val roleAssignment = performanceAssignment?.takeIf(::isReliableAudiobookAssignment)
            val proposedRole = if (draft.kind == AudiobookSegmentKind.NARRATION) {
                narrator
            } else {
                lockedRoles[index]
                    ?: resolveAudiobookRole(roles, roleAssignment?.roleName)
                    ?: narrator
            }
            AudiobookSegmentEntity(
                bookId = bookId,
                chapterIndex = chapterIndex,
                startCharOffset = draft.startCharOffset,
                endCharOffset = draft.endCharOffset,
                roleId = proposedRole.id,
                emotion = normalizeEmotion(performanceAssignment?.emotion),
                instruction = InlineVoiceEventCodec.encode(
                    performanceAssignment?.instruction?.trim()?.takeIf(String::isNotEmpty),
                    performanceAssignment?.events.orEmpty()
                ),
                revision = revision
            )
        }
        audiobookRepository.replaceScript(bookId, chapterIndex, revision, entities)
        return AudiobookScriptResult(
            segments = audiobookRepository.getSegments(bookId, chapterIndex),
            usedAi = aiAssignments.isNotEmpty(),
            chapterTitle = chapter.title,
            body = body,
            unresolvedDialogueCount = ruleSegments.indices.count {
                ruleSegments[it].kind == AudiobookSegmentKind.DIALOGUE && entities[it].roleId == narrator.id &&
                    assignments[it]?.let { assignment -> isReliableAudiobookAssignment(assignment) && assignment.roleName == narrator.name } != true
            }
        )
    }

    private suspend fun runAgentBatch(
        bookId: Long,
        chapterTitle: String,
        previousChapterTail: String,
        roles: List<AudiobookRoleEntity>,
        batch: AudiobookAttributionBatch,
        review: Boolean = false
    ): String {
        val roleList = roles.joinToString("\n") { role ->
            val identity = roleIdentity(role)
            buildString {
                append("- 精确名称：").append(role.name)
                append("；别名：").append(role.aliases.ifBlank { "无" })
                append("；性别：").append(role.gender)
                if (identity.isNotBlank()) append("；身份：").append(identity)
            }
        }
        val reviewHint = if (review) "这是对证据不足对白的复核。只处理下列待标注 ID，忽略其他 target 标记。核对称呼、代词、动作与问答承接；仍不确定时输出 null，不猜测。" else ""
        val targetIds = batch.targetIndices.sorted().joinToString(",")
        val history = listOf(
            ChatMessage(
                ChatRole.SYSTEM,
                buildScriptDirectorSystemPrompt(ActiveNarrationStyle.current)
            ),
            ChatMessage(
                ChatRole.USER,
                """
                $reviewHint
                章节：$chapterTitle
                待标注 segment_id：$targetIds

                角色档案：
                $roleList

                上一章末尾（仅用于章节开头的指代承接，不要标注）：
                ${previousChapterTail.ifBlank { "无" }}

                连续章节原文：
                ${batch.markedContext}
                """.trimIndent()
            )
        )
        val output = StringBuilder()
        agentLoop.runDetached(
            history = history,
            tools = emptyList(),
            maxRounds = 1,
            modelRole = if (review) ModelRole.CHAT else ModelRole.CHEAP
        ).collect { event ->
            if (event is AgentEvent.Text) output.append(event.text)
        }
        return output.toString()
    }

    private suspend fun previousChapterTail(bookId: Long, chapterIndex: Int): String {
        val previous = libraryRepository.getChapters(bookId)
            .filter { it.chapterIndex < chapterIndex }
            .maxByOrNull { it.chapterIndex }
            ?: return ""
        return libraryRepository.readChapterText(bookId, previous)
            .takeLast(PREVIOUS_CHAPTER_CONTEXT_CHARS)
            .trim()
    }

    private fun roleIdentity(role: AudiobookRoleEntity): String = runCatching {
        AiJson.parseToJsonElement(role.extraJson).jsonObject["identity"]
            ?.jsonPrimitive
            ?.contentOrNull
            ?.trim()
            .orEmpty()
    }.getOrDefault("")

    private fun normalizeEmotion(value: String?): String = value?.trim()
        ?.takeIf { it in VALID_EMOTIONS } ?: "中性"

    private companion object {
        val VALID_EMOTIONS = setOf("开心", "悲伤", "愤怒", "恐惧", "厌恶", "惊讶", "中性")
        const val LOCAL_LOCK_CONFIDENCE = 0.85f
        const val PREVIOUS_CHAPTER_CONTEXT_CHARS = 1_200
    }
}

/** Regex guesses may include actions or addressed people; only exact known names can be locked. */
internal fun resolveExplicitAudiobookRole(roles: List<AudiobookRoleEntity>, name: String): AudiobookRoleEntity? {
    val matches = roles.filter { role ->
        (listOf(role.name) + role.aliases.split(',', '，', ';', '；')).any { it.trim() == name.trim() }
    }
    return matches.singleOrNull()
}

/** 角色名允许别名、括号说明和轻微格式差异，但避免把“他/她/对白”误配成人物。 */
internal fun resolveAudiobookRole(
    roles: List<AudiobookRoleEntity>,
    proposedName: String?
): AudiobookRoleEntity? {
    val raw = proposedName?.trim().orEmpty()
    if (raw.isBlank() || raw in setOf("对白", "未知", "角色", "null")) return null
    val normalized = normalizeRoleName(raw)
    if (normalized.isBlank()) return null
    val candidates = roles.flatMap { role ->
        (listOf(role.name) + role.aliases.split(',', '，', ';', '；'))
            .map(String::trim)
            .filter(String::isNotEmpty)
            .map { alias -> role to normalizeRoleName(alias) }
    }
    val exact = candidates.filter { (_, alias) -> alias == normalized }.map { it.first }.distinctBy { it.id }
    if (exact.size == 1) return exact.single()
    if (exact.size > 1) return null
    if (normalized.length < 2) return null
    val matching = candidates.filter { (_, alias) -> alias.length >= 2 && normalized.contains(alias) }
        .map { it.first }.distinctBy { it.id }
    return matching.singleOrNull()
}

private fun normalizeRoleName(value: String): String = value
    .lowercase()
    .replace(Regex("[\\s·•._—-]"), "")
    .replace(Regex("[（(【\\[].*?[）)】\\]]"), "")
    .replace(Regex("[^\\p{L}\\p{N}]"), "")

internal fun buildScriptDirectorSystemPrompt(style: NarrationStyle): String {
    val eventRule = when (style) {
        NarrationStyle.THEATER ->
            "- 当前为 THEATER（剧场）档：允许为对白返回可选 events 数组（每句 0-3 个），用于标注句内局部微表情或停顿；常用标签：[轻笑]、[叹气]、[耳语]、[短暂停顿]、[强调]、[抽泣]、[喘息]。每项为 {\"tag\":\"轻笑\",\"before\":\"明天\",\"occurrence\":1}（before 为原文精确子串，空串表段首；occurrence 为第 N 次出现，从 1 开始）。无必要时留空数组。"
        NarrationStyle.NATURAL ->
            "- 当前为 NATURAL（自然）档：表演保持克制耐听、不堆砌修饰；默认省略 events（或留空数组），仅在极关键转折处最多给 1 个极轻的局部事件。"
    }
    val exampleEvents = if (style == NarrationStyle.THEATER) {
        ""","events":[{"tag":"轻笑","before":"明天","occurrence":1}]"""
    } else {
        ""
    }
    return """
        你是中文小说有声书的对白归因与广播剧导演专家。程序已经锁定对白边界，并把对白嵌入连续原文：
        - target="true" 的 dialogue 必须标注；存在 locked_speaker 时，role 必须原样复制该名称，禁止修改，但仍要判断情绪和表演方式。
        - 按证据优先级判断说话人：对白前后明确“某人说/问/答” > 同段动作与称呼 > 代词与人物指代 > 连续对话的问答、轮替和话题承接 > 规则猜测。
        - 连续对话不能机械地全部继承上一人；只有文本支持时才使用轮替。不要根据角色性别、声音或主角地位臆测。
        - dialogue 是待分类候选，不一定是真正对白。独立方括号可能是人物发言，也可能是系统提示；引号可能是引用或强调。系统提示、引用、强调、无说话人的叙述使用“旁白”，真正对白再判断人物。
        - role 必须逐字使用角色表中的精确名称；没有足够证据时输出 null 和低置信度，不得为凑齐结果编造角色。
        - confidence 为 0 到 1；evidence 用不超过 24 个中文字概括直接证据。
        - 表演导演核心准则（通读完整上下文后再定读法）：
          1. 先结合前后文潜台词、人物关系与场景氛围再决定整句读法，禁止孤立看单句字面标点。
          2. 情绪强度从轻起步，不滥用夸张强标签；平时对话优先“中性”或轻量描述。
          3. 音量（轻声/正常/高声）与语速（慢/适中/急促）分开判断，不要把轻声一律等同于慢速。
          4. 禁止使用“假装”“故作”或否定式描述（如“没有生气”“不是很高兴”），请直接写可表演的正向声音状态（如“平稳压低声音，语速适中”）。
        - 情绪 emotion 仅作弱参考（可写开心、悲伤、愤怒、恐惧、厌恶、惊讶、中性之一，不确定写“中性”）。
        - instruction 是自由自然语言演播导演指导：用 1 句简短具体的正向表演描述指导配音员怎么说；毫无语气起伏的过渡句可留空。
        $eventRule
        - 表演指导、events 与小说原文严格分离，绝不改写、删减或把指令文字塞进原文中。
        只输出 JSON，不要 Markdown。格式：
        {"assignments":[{"segment_id":1,"role":"角色表中的精确名称","confidence":0.92,"evidence":"后置‘苏晚说’","emotion":"中性","instruction":"压低声音带着试探，语速适中，句末稍作停顿"$exampleEvents}]}
        每个指定 segment_id 必须输出且只能输出一次，不得输出其他 ID。
    """.trimIndent()
}

internal fun isReliableAudiobookAssignment(assignment: ParsedAudiobookAssignment): Boolean =
    assignment.confidence?.let { it.isFinite() && it >= 0.65f } == true && !assignment.roleName.isNullOrBlank()
