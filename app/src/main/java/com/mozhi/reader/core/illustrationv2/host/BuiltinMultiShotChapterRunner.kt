package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatOptions
import com.mozhi.reader.ai.client.ChatStreamSupport
import com.mozhi.reader.ai.client.NovelAiPromptBudgeter
import com.mozhi.reader.ai.client.PixivSearchPromptSupport
import com.mozhi.reader.ai.client.ResolvedChatClient
import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.ai.director.MultiCharacterInteractionSupport
import com.mozhi.reader.ai.director.MultiCharacterProfile
import com.mozhi.reader.ai.director.ShotPacingPlanner
import com.mozhi.reader.ai.director.ShotPacingTracker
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
import com.mozhi.reader.ai.media.ComicPanelMode
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.NsfwPromptSanitizer
import com.mozhi.reader.core.illustration.automation.IllustrationLiveProgressStore
import com.mozhi.reader.core.illustration.vision.StylePresetStore
import com.mozhi.reader.ai.stpreset.StDirectorCharacter
import com.mozhi.reader.ai.stpreset.StDirectorImage
import com.mozhi.reader.ai.stpreset.StDirectorSnapshot
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Default (no ST preset) single-call-per-floor multi-shot chapter pipeline built on
 * [BuiltinMultiShotPlanner] + [BuiltinShotCompiler]. The compiled prompts are stored in the same
 * frozen [StDirectorSnapshot] shape the ST route uses, so later per-shot analysis stays local/zero-LLM.
 */
internal object BuiltinMultiShotChapterRunner {
    private const val BUILTIN_PRESET_ID = "builtin-multi-shot"
    private const val BUILTIN_PRESET_NAME = "内置单次多镜规划"
    private const val STREAM_IDLE_TIMEOUT_MS = ChatStreamSupport.DEFAULT_STREAM_IDLE_TIMEOUT_MS

    data class StreamingResult(
        val shots: List<CompiledBuiltinShot>,
        val loreHits: List<FrozenLoreHit>,
        val readableEnd: Int,
        val body: String
    )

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
        previousChapterSummary: String = "",
        isNsfw: Boolean = false
    ): GenerationSession? {
        val current = runtime.context(bookId, chapterIndex, fullChapterAuthorized, includeSoftCharacters = true, isNsfw = isNsfw)
        val readableEnd = current.readableEnd
        if (readableEnd <= 0 || readableEnd > current.body.length) return null
        val loreSnapshot = runtime.augmentedLore(bookId, runtime.lore.snapshot(bookId))
        val matchedLore = LoreMatcher.match(loreSnapshot.entries, current.body.substring(0, readableEnd), "")
        val visualEntries = (matchedLore.constant + matchedLore.triggered)
            .filterNot { StylePresetStore.isStyleLoreEntry(it.id) }
        val loreHits = visualEntries.map { entry ->
            FrozenLoreHit(entry.id, entry.title, entry.constant, entry.matchedKeys, entry.content.take(200))
        }
        val effectiveInstruction = ChapterNsfwRoutingSupport.appendNsfwGuidance(instruction, isNsfw)
        val compiled = planAndCompileStreaming(
            runtime = runtime,
            chat = chat,
            current = current,
            bookId = bookId,
            chapterIndex = chapterIndex,
            selections = selections,
            schemeId = schemeId,
            instruction = effectiveInstruction,
            imageLimit = imageLimit,
            maxFloorChars = maxFloorChars,
            previousChapterSummary = previousChapterSummary,
            visualLore = formatVisualLore(visualEntries),
            isNsfw = isNsfw
        )
        if (compiled.isEmpty()) return null
        val passages = compiled.map { it.passage }
        val base = ChapterNsfwRoutingSupport.applyNsfwSnapshot(
            runtime.snapshot(bookId, chapterIndex, passages, selections, schemeId, effectiveInstruction, fullChapterAuthorized),
            isNsfw
        )
        val capabilities = runCatching {
            val resolved = runtime.clients.imageGeneration(schemeId)
            PixivSearchPromptSupport.effectiveCapabilities(resolved.settings?.provider, resolved.client.capabilities)
        }.getOrElse { ImageCapabilities(tags = true) }
        val input = base.copy(stDirector = buildSnapshot(compiled, loreHits, capabilities))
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

    /**
     * Streams multi-shot planning across chapter floors, compiling and anchoring each closed shot
     * immediately via [onShotCompiled] so downstream generation can start on shot #1 right away.
     */
    suspend fun runStreaming(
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
        previousChapterSummary: String = "",
        isNsfw: Boolean = false,
        onShotCompiled: suspend (CompiledBuiltinShot, List<FrozenLoreHit>, Int) -> Unit
    ): StreamingResult? {
        val current = runtime.context(bookId, chapterIndex, fullChapterAuthorized, includeSoftCharacters = true, isNsfw = isNsfw)
        val readableEnd = current.readableEnd
        if (readableEnd <= 0 || readableEnd > current.body.length) return null
        val loreSnapshot = runtime.augmentedLore(bookId, runtime.lore.snapshot(bookId))
        val matchedLore = LoreMatcher.match(loreSnapshot.entries, current.body.substring(0, readableEnd), "")
        val visualEntries = (matchedLore.constant + matchedLore.triggered)
            .filterNot { StylePresetStore.isStyleLoreEntry(it.id) }
        val loreHits = visualEntries.map { entry ->
            FrozenLoreHit(entry.id, entry.title, entry.constant, entry.matchedKeys, entry.content.take(200))
        }
        val totalLimit = imageLimit.coerceIn(1, BuiltinMultiShotPlanner.MAX_IMAGES)
        val effectiveInstruction = ChapterNsfwRoutingSupport.appendNsfwGuidance(instruction, isNsfw)
        val compiled = planAndCompileStreaming(
            runtime = runtime,
            chat = chat,
            current = current,
            bookId = bookId,
            chapterIndex = chapterIndex,
            selections = selections,
            schemeId = schemeId,
            instruction = effectiveInstruction,
            imageLimit = totalLimit,
            maxFloorChars = maxFloorChars,
            previousChapterSummary = previousChapterSummary,
            visualLore = formatVisualLore(visualEntries),
            isNsfw = isNsfw,
            onShotCompiled = { shot -> onShotCompiled(shot, loreHits, totalLimit) }
        )
        return if (compiled.isEmpty()) null else StreamingResult(compiled, loreHits, readableEnd, current.body)
    }

    private suspend fun planAndCompileStreaming(
        runtime: NovelAiIllustrationRuntime,
        chat: ResolvedChatClient,
        current: HostChapterContext,
        bookId: Long,
        chapterIndex: Int,
        selections: List<HostCharacterSelection>,
        schemeId: String,
        instruction: String,
        imageLimit: Int,
        maxFloorChars: Int,
        previousChapterSummary: String,
        visualLore: String,
        isNsfw: Boolean = false,
        onShotCompiled: (suspend (CompiledBuiltinShot) -> Unit)? = null
    ): List<CompiledBuiltinShot> {
        val readableEnd = current.readableEnd
        val resolvedImage = runCatching { runtime.clients.imageGeneration(schemeId) }.getOrNull()
        val apiSettings = resolvedImage?.settings ?: runCatching { runtime.apiSettings.current() }.getOrNull()
        val capabilities = PixivSearchPromptSupport.effectiveCapabilities(
            apiSettings?.provider,
            resolvedImage?.client?.capabilities ?: ImageCapabilities(tags = true)
        )
        val isPixiv = capabilities.pixivTagSearch
        val activeStyle = if (isPixiv) null else runCatching { runtime.stylePresets.activeStyleForBook(bookId) }.getOrNull()
        val bookDefaultSize = if (isPixiv) null else apiSettings?.let { stylePresetTargetSize(activeStyle, it) }
        val freeTierOnly = apiSettings?.usesSafeSizeLock() == true
        val promptMaxChars = capabilities.maxPromptChars ?: NovelAiPromptBudgeter.DEFAULT_MAX_CHARS
        val comicPanelMode = ComicPanelMode.SINGLE
        val cast = buildCast(runtime, bookId, chapterIndex, current, selections, capabilities, isNsfw = isNsfw)
        val floors = ChapterFloorSplitter.split(body = current.body, maxFloorChars = maxFloorChars, readableEnd = readableEnd)
        if (floors.isEmpty()) return emptyList()
        val totalLimit = imageLimit.coerceIn(1, BuiltinMultiShotPlanner.MAX_IMAGES)
        val allCompiled = ArrayList<CompiledBuiltinShot>()
        var rollingSummary = previousChapterSummary.trim()
        val previousCompositions = ArrayList<String>()
        val pacingTracker = ShotPacingTracker().also { it.ensureChapter("$bookId:$chapterIndex") }
        var nextOrder = 0
        var lastAnchorStart = -1
        // Keep stylePrefix empty here because styleAwareDirectorSnapshot() merges it into qualityPrefix downstream (StPresetFrozenPrompt.freeze).
        fun compileFloorBatch(shots: List<BuiltinPlannedShot>) = BuiltinShotCompiler.compileWithCursor(
            body = current.body, chapterIndex = chapterIndex, readableEnd = readableEnd, shots = shots, cast = cast,
            stableAnchor = "", startOrder = nextOrder, useTags = capabilities.tags, requireEnglish = !capabilities.multilingual,
            isNsfw = isNsfw, initialLastStart = lastAnchorStart, streamingOrder = true, comicPanelMode = comicPanelMode,
            stylePrefix = "", bookDefaultSize = bookDefaultSize, preserveExactStylePrefix = false,
            promptMaxChars = promptMaxChars, freeTierOnly = freeTierOnly, pixivSearchMode = isPixiv
        )
        for ((index, floor) in floors.withIndex()) {
            val remaining = totalLimit - allCompiled.size
            if (remaining <= 0) break
            IllustrationLiveProgressStore.updateFloor(bookId, chapterIndex, index + 1, floors.size, isNsfw)
            val floorLimit = minOf(remaining, allocateFloorLimit(totalLimit, floors.size, index))
            val pacingSuggestion = pacingTracker.suggestNext(
                hasMultipleCharacters = cast.size >= 2,
                explicitUserInstruction = instruction
            )
            val floorInstruction = if (isPixiv) instruction
            else ShotPacingPlanner.appendGuidance(instruction, pacingSuggestion, pacingTracker.recent())
            val request = BuiltinPlanRequest(
                text = floor.text,
                imageLimit = floorLimit,
                chapterTitle = current.chapterTitle,
                characters = cast,
                previousChapterSummary = rollingSummary,
                instruction = floorInstruction,
                visualLore = visualLore,
                useTags = capabilities.tags,
                isNsfw = isNsfw,
                previousCompositions = if (isPixiv) emptyList() else (previousCompositions + pacingTracker.previousCompositionSummaries()).distinct().takeLast(6),
                pixivSearchMode = isPixiv
            )
            val messages = BuiltinMultiShotPlanner.buildMessages(request)
            val options = chat.options.copy(reasoning = null)
            var floorAcceptedCount = 0
            val floorShots = requestFloorShots(
                chat = chat,
                messages = messages,
                options = options,
                idleTimeoutMs = STREAM_IDLE_TIMEOUT_MS,
                onShotClosed = if (onShotCompiled == null) null else { shot ->
                    if (floorAcceptedCount >= floorLimit || allCompiled.size >= totalLimit) return@requestFloorShots
                    val compiledBatch = compileFloorBatch(listOf(shot))
                    lastAnchorStart = compiledBatch.lastStart
                    val compiled = compiledBatch.shots.firstOrNull() ?: return@requestFloorShots
                    floorAcceptedCount++
                    nextOrder++
                    allCompiled += compiled
                    onShotCompiled(compiled)
                }
            )
            if (onShotCompiled == null) {
                val accepted = floorShots.take(floorLimit)
                if (accepted.isNotEmpty()) {
                    val compiledBatch = compileFloorBatch(accepted)
                    lastAnchorStart = compiledBatch.lastStart
                    nextOrder += compiledBatch.shots.size
                    allCompiled += compiledBatch.shots
                }
            } else if (floorAcceptedCount == 0 && floorShots.isNotEmpty()) {
                val compiledBatch = compileFloorBatch(floorShots.take(floorLimit))
                lastAnchorStart = compiledBatch.lastStart
                for (shot in compiledBatch.shots) {
                    if (allCompiled.size >= totalLimit) break
                    nextOrder++
                    allCompiled += shot
                    onShotCompiled(shot)
                }
            }
            val acceptedForSummary = floorShots.take(floorLimit)
            val titles = acceptedForSummary.map { it.title.ifBlank { it.moment } }.filter(String::isNotBlank)
            if (titles.isNotEmpty()) {
                val previousFloor = "上一段镜头：" + titles.joinToString("; ")
                rollingSummary = listOf(rollingSummary, previousFloor).filter(String::isNotBlank).joinToString("\n")
            }
            acceptedForSummary.forEach { planned ->
                val comp = listOf(planned.composition.shot, planned.composition.camera)
                    .map(String::trim)
                    .filter(String::isNotBlank)
                    .joinToString(" / ")
                if (comp.isNotBlank()) {
                    previousCompositions += comp
                    pacingTracker.record(comp)
                }
            }
        }
        return allCompiled
    }

    private suspend fun requestFloorShots(
        chat: ResolvedChatClient,
        messages: List<ChatMessage>,
        options: ChatOptions,
        idleTimeoutMs: Long,
        onShotClosed: (suspend (BuiltinPlannedShot) -> Unit)? = null
    ): List<BuiltinPlannedShot> {
        val streamed = ArrayList<BuiltinPlannedShot>()
        val emittedKeys = LinkedHashSet<String>()
        val emitQueue = Channel<BuiltinPlannedShot>(Channel.UNLIMITED)
        return coroutineScope {
            val emitterJob = if (onShotClosed != null) {
                launch {
                    for (shot in emitQueue) onShotClosed(shot)
                }
            } else null
            var parser = StreamingMultiShotParser { }
            val reply = ChatStreamSupport.chatStreamingWithRetry(
                client = chat.client,
                messages = messages,
                options = options,
                idleTimeoutMs = idleTimeoutMs,
                onAttemptStart = {
                    var seenInAttempt = 0
                    parser = StreamingMultiShotParser { block ->
                        BuiltinMultiShotPlanner.parseShot(block)?.let { shot ->
                            val key = StDirectorHostSupport.normalizedStreamShotKey(
                                anchor = shot.source,
                                scene = listOf(shot.scene, shot.title, shot.moment).filter(String::isNotBlank).joinToString("|"),
                                fallbackIndex = seenInAttempt
                            )
                            seenInAttempt++
                            val shouldEmit = synchronized(streamed) {
                                if (emittedKeys.add(key)) {
                                    streamed += shot
                                    true
                                } else false
                            }
                            if (shouldEmit && onShotClosed != null) {
                                emitQueue.trySend(shot)
                            }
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
            emitQueue.close()
            emitterJob?.join()
            val streamedShots = synchronized(streamed) { streamed.toList() }
            if (streamedShots.isNotEmpty()) streamedShots else BuiltinMultiShotPlanner.parse(reply)
        }
    }

    internal fun buildSnapshot(
        compiled: List<CompiledBuiltinShot>,
        loreHits: List<FrozenLoreHit>,
        capabilities: ImageCapabilities = ImageCapabilities(tags = true, perCharacterPrompt = true)
    ): StDirectorSnapshot = StDirectorSnapshot(
        presetId = BUILTIN_PRESET_ID,
        presetName = BUILTIN_PRESET_NAME,
        loreHits = loreHits,
        images = compiled.map { shot ->
            toStDirectorImage(
                shot = shot,
                perCharacterPrompt = capabilities.perCharacterPrompt,
                useTags = capabilities.tags,
                multilingual = capabilities.multilingual,
                pixivSearchMode = capabilities.pixivTagSearch
            )
        }
    )

    internal fun toStDirectorImage(
        shot: CompiledBuiltinShot,
        perCharacterPrompt: Boolean = true,
        useTags: Boolean = true,
        multilingual: Boolean = false,
        pixivSearchMode: Boolean = false
    ): StDirectorImage {
        if (pixivSearchMode) {
            return StDirectorImage(
                order = shot.order,
                regex = shot.anchorText,
                titleStyled = shot.title,
                size = "",
                sceneComposition = shot.positive,
                characters = emptyList(),
                characterKeys = shot.characterKeys,
                characterKeysResolved = true
            )
        }
        val refined = MultiCharacterInteractionSupport.refineShot(
            positive = shot.positive,
            characters = shot.characterPrompts,
            centers = shot.characterCenters,
            profiles = shot.planned.characters.mapIndexed { idx, plannedChar ->
                MultiCharacterProfile(
                    key = shot.characterKeys.getOrElse(idx) { "" },
                    name = plannedChar.name,
                    gender = plannedChar.gender
                )
            },
            interactionHint = shot.planned.interaction,
            perCharacterPrompt = perCharacterPrompt,
            useTags = useTags,
            multilingual = multilingual,
            isNsfw = shot.rating == "nsfw"
        )
        return StDirectorImage(
            order = shot.order,
            regex = shot.anchorText,
            titleStyled = shot.title,
            size = shot.size,
            sceneComposition = refined.positive,
            characters = refined.characters.mapIndexed { index, prompt ->
                StDirectorCharacter(
                    index = index,
                    prompt = prompt,
                    centers = refined.centers.getOrElse(index) { "0.5,0.5" },
                    uc = refined.characterNegatives.getOrElse(index) { "" }
                )
            },
            characterKeys = shot.characterKeys,
            characterKeysResolved = true
        )
    }

    private val EMPTY_IMAGES_ARRAY = Regex(""""images"\s*:\s*\[\s*\]""")

    private fun formatVisualLore(entries: List<ActiveLore>): String =
        entries.joinToString("\n") { entry ->
            val title = entry.title.ifBlank { entry.id }
            "- $title: ${entry.content.trim()}"
        }

    private suspend fun buildCast(
        runtime: NovelAiIllustrationRuntime,
        bookId: Long,
        chapterIndex: Int,
        current: HostChapterContext,
        selections: List<HostCharacterSelection>,
        capabilities: ImageCapabilities,
        isNsfw: Boolean = false
    ): List<BuiltinCastMember> {
        val selectionByKey = selections.associateBy { it.characterKey }
        val selected = if (selections.isEmpty()) current.characters
        else current.characters.filter { it.key in selectionByKey }
        return selected.mapNotNull { character ->
            val selection = selectionByKey[character.key]
            val look = selection?.let { sel -> character.appearances.firstOrNull { it.id == sel.appearanceId } }
                ?: character.appearances.firstOrNull() ?: return@mapNotNull null
            val rawAppearance = if (!capabilities.multilingual) {
                BuiltinCharacterDnaSupport.resolveEnglishAppearanceTags(runtime, bookId, character.key, look)
            } else {
                look.natural.ifBlank { look.tags }.trim()
            }
            val appearance = if (isNsfw) {
                NsfwPromptSanitizer.stripWardrobeTokens(rawAppearance, tags = capabilities.tags && !rawAppearance.containsHan())
            } else rawAppearance
            val selectedOutfit = selection?.outfitId?.let { id -> current.outfits.firstOrNull { it.id == id } }
            val outfit = ChapterWardrobeAndDnaSupport.resolveCharacterOutfit(
                runtime, bookId, chapterIndex, character, selectedOutfit,
                current.body, current.chapterTitle, isNsfw, capabilities.multilingual
            )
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
