package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatOptions
import com.mozhi.reader.ai.client.ChatStreamSupport
import com.mozhi.reader.ai.client.ResolvedChatClient
import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.ai.illustrationv2.BuiltinCastMember
import com.mozhi.reader.ai.illustrationv2.BuiltinMultiShotPlanner
import com.mozhi.reader.ai.illustrationv2.BuiltinPlanRequest
import com.mozhi.reader.ai.illustrationv2.BuiltinPlannedShot
import com.mozhi.reader.ai.illustrationv2.BuiltinShotCompiler
import com.mozhi.reader.ai.illustrationv2.ChapterFloor
import com.mozhi.reader.ai.illustrationv2.ChapterFloorSplitter
import com.mozhi.reader.ai.illustrationv2.CompiledBuiltinShot
import com.mozhi.reader.ai.illustrationv2.FrozenLoreHit
import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.ProposedShot
import com.mozhi.reader.ai.illustrationv2.StreamingMultiShotParser
import com.mozhi.reader.ai.lorebook.ActiveLore
import com.mozhi.reader.ai.lorebook.LoreMatcher
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.core.illustration.vision.StylePresetStore
import com.mozhi.reader.ai.stpreset.StDirectorCharacter
import com.mozhi.reader.ai.stpreset.StDirectorImage
import com.mozhi.reader.ai.stpreset.StDirectorSnapshot

/**
 * Default (no ST preset) single-call-per-floor multi-shot chapter pipeline built on
 * [BuiltinMultiShotPlanner] + [BuiltinShotCompiler]. The compiled prompts are stored in the same
 * frozen [StDirectorSnapshot] shape the ST route uses, so later per-shot analysis stays local/zero-LLM.
 */
internal object BuiltinMultiShotChapterRunner {
    private const val BUILTIN_PRESET_ID = "builtin-multi-shot"
    private const val BUILTIN_PRESET_NAME = "内置单次多镜规划"
    private const val STREAM_IDLE_TIMEOUT_MS = ChatStreamSupport.DEFAULT_STREAM_IDLE_TIMEOUT_MS

    suspend fun run(
        runtime: NovelAiIllustrationRuntime,
        chat: ResolvedChatClient,
        bookId: Long,
        chapterIndex: Int,
        selections: List<HostCharacterSelection>,
        schemeId: String,
        instruction: String = "",
        fullChapterAuthorized: Boolean = false,
        imageLimit: Int = 4,
        maxFloorChars: Int = ChapterFloorSplitter.DEFAULT_MAX_FLOOR_CHARS,
        previousChapterSummary: String = ""
    ): GenerationSession? {
        val current = runtime.context(bookId, chapterIndex, fullChapterAuthorized, includeSoftCharacters = true)
        val readableEnd = current.readableEnd
        if (readableEnd <= 0 || readableEnd > current.body.length) return null
        // 画风元数据已本地确定性并入导演快照的 qualityPrefix/negativePrompt，这里只把常驻与命中世界书
        // 传给分镜规划模型，并把命中的条目写入 StDirectorSnapshot.loreHits 供镜头详情审计展示。
        val loreSnapshot = runtime.augmentedLore(bookId, runtime.lore.snapshot(bookId))
        val matchedLore = LoreMatcher.match(loreSnapshot.entries, current.body.substring(0, readableEnd), "")
        val visualEntries = (matchedLore.constant + matchedLore.triggered)
            .filterNot { StylePresetStore.isStyleLoreEntry(it.id) }
        val visualLore = formatVisualLore(visualEntries)
        val loreHits = visualEntries.map { entry ->
            FrozenLoreHit(entry.id, entry.title, entry.constant, entry.matchedKeys, entry.content.take(200))
        }
        val capabilities = runCatching { runtime.clients.imageGeneration(schemeId).client.capabilities }
            .getOrElse { ImageCapabilities(tags = true) }
        val cast = buildCast(current, selections, capabilities)
        val floors = ChapterFloorSplitter.split(
            body = current.body,
            maxFloorChars = maxFloorChars,
            readableEnd = readableEnd
        )
        if (floors.isEmpty()) return null
        val totalLimit = imageLimit.coerceIn(1, BuiltinMultiShotPlanner.MAX_IMAGES)
        val planned = ArrayList<BuiltinPlannedShot>()
        var rollingSummary = previousChapterSummary.trim()
        for ((index, floor) in floors.withIndex()) {
            val floorLimit = allocateFloorLimit(totalLimit, floors.size, index)
            val request = BuiltinPlanRequest(
                text = floor.text,
                imageLimit = floorLimit,
                chapterTitle = current.chapterTitle,
                characters = cast,
                previousChapterSummary = rollingSummary,
                instruction = instruction,
                visualLore = visualLore,
                useTags = capabilities.tags
            )
            val messages = BuiltinMultiShotPlanner.buildMessages(request)
            val options = chat.options.copy(reasoning = null)
            val floorShots = requestFloorShots(chat, messages, options, STREAM_IDLE_TIMEOUT_MS)
            if (floorShots.isEmpty()) continue
            val accepted = floorShots.take(floorLimit)
            planned += accepted
            val titles = accepted.map { it.title.ifBlank { it.moment } }.filter(String::isNotBlank)
            if (titles.isNotEmpty()) {
                val previousFloor = "上一段镜头：" + titles.joinToString("; ")
                rollingSummary = listOf(rollingSummary, previousFloor).filter(String::isNotBlank).joinToString("\n")
            }
        }
        if (planned.isEmpty()) return null
        val capped = planned.take(totalLimit)
        val compiled = BuiltinShotCompiler.compile(
            body = current.body,
            chapterIndex = chapterIndex,
            readableEnd = readableEnd,
            shots = capped,
            cast = cast,
            stableAnchor = "",
            startOrder = 0,
            useTags = capabilities.tags,
            requireEnglish = !capabilities.multilingual
        )
        if (compiled.isEmpty()) return null
        val passages = compiled.map { it.passage }
        val base = runtime.snapshot(
            bookId, chapterIndex, passages, selections, schemeId, instruction, fullChapterAuthorized
        )
        val input = base.copy(stDirector = buildSnapshot(compiled, loreHits))
        val proposals = compiled.map { shot ->
            ProposedShot(
                passageIds = listOf(shot.passage.id),
                summary = shot.summary,
                suggestedFraming = shot.size,
                characterKeys = shot.characterKeys
            )
        }
        val windows = passages.map { passage ->
            LoreMatcher.windowBefore(current.body, passage.startOffset, readableEnd)
        }
        return runtime.sessions.create(input, compiled.map { listOf(it.passage.id) }, proposals, windows)
    }

    private suspend fun requestFloorShots(
        chat: ResolvedChatClient,
        messages: List<ChatMessage>,
        options: ChatOptions,
        idleTimeoutMs: Long
    ): List<BuiltinPlannedShot> {
        val streamed = ArrayList<BuiltinPlannedShot>()
        var parser = StreamingMultiShotParser { }
        val reply = ChatStreamSupport.chatStreamingWithRetry(
            client = chat.client,
            messages = messages,
            options = options,
            idleTimeoutMs = idleTimeoutMs,
            onAttemptStart = {
                synchronized(streamed) { streamed.clear() }
                parser = StreamingMultiShotParser { block ->
                    BuiltinMultiShotPlanner.parseShot(block)?.let { shot ->
                        synchronized(streamed) { streamed += shot }
                    }
                }
            },
            onTextDelta = { delta -> parser.feed(delta) },
            isTruncatedReply = { candidate ->
                parser.finish()
                val hasStreamed = synchronized(streamed) { streamed.isNotEmpty() }
                !hasStreamed &&
                    BuiltinMultiShotPlanner.parse(candidate).isEmpty() &&
                    !EMPTY_IMAGES_ARRAY.containsMatchIn(candidate)
            }
        )
        parser.finish()
        val streamedShots = synchronized(streamed) { streamed.toList() }
        if (streamedShots.isNotEmpty()) return streamedShots
        return BuiltinMultiShotPlanner.parse(reply)
    }

    private val EMPTY_IMAGES_ARRAY = Regex(""""images"\s*:\s*\[\s*\]""")

    private fun formatVisualLore(entries: List<ActiveLore>): String =
        entries.joinToString("\n") { entry ->
            val title = entry.title.ifBlank { entry.id }
            "- $title: ${entry.content.trim()}"
        }

    private fun buildSnapshot(compiled: List<CompiledBuiltinShot>, loreHits: List<FrozenLoreHit>): StDirectorSnapshot = StDirectorSnapshot(
        presetId = BUILTIN_PRESET_ID,
        presetName = BUILTIN_PRESET_NAME,
        loreHits = loreHits,
        images = compiled.map { shot ->
            StDirectorImage(
                order = shot.order,
                regex = shot.anchorText,
                titleStyled = shot.title,
                size = shot.size,
                sceneComposition = shot.positive,
                characters = shot.characterPrompts.mapIndexed { index, prompt ->
                    StDirectorCharacter(
                        index = index,
                        prompt = prompt,
                        centers = shot.characterCenters.getOrElse(index) { "0.5,0.5" },
                        uc = ""
                    )
                },
                characterKeys = shot.characterKeys,
                characterKeysResolved = true
            )
        }
    )

    private fun buildCast(
        current: HostChapterContext,
        selections: List<HostCharacterSelection>,
        capabilities: ImageCapabilities
    ): List<BuiltinCastMember> {
        val selectionByKey = selections.associateBy { it.characterKey }
        val selected = if (selections.isEmpty()) current.characters
        else current.characters.filter { it.key in selectionByKey }
        return selected.mapNotNull { character ->
            val selection = selectionByKey[character.key]
            val look = selection?.let { sel -> character.appearances.firstOrNull { it.id == sel.appearanceId } }
                ?: character.appearances.firstOrNull() ?: return@mapNotNull null
            val appearance = if (!capabilities.multilingual) {
                look.tags.trim().takeIf { it.isNotBlank() && !it.containsHan() }
                    ?: look.natural.trim()
            } else {
                look.natural.ifBlank { look.tags }.trim()
            }
            val outfit = selection?.outfitId
                ?.let { id -> current.outfits.firstOrNull { it.id == id }?.detail }
                .orEmpty().trim()
            BuiltinCastMember(
                key = character.key,
                name = character.name,
                appearance = appearance,
                outfit = outfit,
                aliases = character.aliases
            )
        }
    }

    private fun allocateFloorLimit(total: Int, floorCount: Int, index: Int): Int {
        if (floorCount <= 1) return total
        val base = total / floorCount
        val extra = total % floorCount
        return (base + if (index < extra) 1 else 0).coerceAtLeast(1)
    }
}