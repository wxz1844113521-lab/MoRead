package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.client.ChatStreamSupport
import com.mozhi.reader.ai.client.UncensoredModelUnavailableException
import com.mozhi.reader.ai.client.UncensoredPromptBudgetGuard
import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.ai.illustrationv2.AsyncStatusReplyGuard
import com.mozhi.reader.ai.illustrationv2.ChapterFloorSplitter
import com.mozhi.reader.ai.illustrationv2.FrozenLoreHit
import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.ProposedShot
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.lorebook.LoreMatcher
import com.mozhi.reader.ai.media.NsfwPromptSanitizer
import com.mozhi.reader.ai.stpreset.StChatu8Compat
import com.mozhi.reader.ai.stpreset.StDirectorImage
import com.mozhi.reader.ai.stpreset.StDirectorSnapshot
import com.mozhi.reader.ai.stpreset.StImageReplyParser
import com.mozhi.reader.ai.stpreset.StPresetDirector
import com.mozhi.reader.ai.stpreset.StShotAnchorMapper
import com.mozhi.reader.ai.stpreset.StreamingStImageParser
import com.mozhi.reader.ai.stpreset.toDirectorImage
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustration.automation.IllustrationLiveProgressStore
import com.mozhi.reader.core.illustration.automation.resolveChapterShotLimit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

/**
 * ST 多图导演的宿主支撑：从运行时抽出整章入口，补齐上一章末尾上下文（`{{上下文}}`），
 * 并在写入冻结快照前展开 `$角色名$` / `$服装名$` 与剥除未命中的 `$...$` 占位词。
 */
internal object StDirectorHostSupport {

    data class StreamedStShot(
        val presetId: String,
        val presetName: String,
        val image: StDirectorImage,
        val passage: SelectedPassage,
        val proposal: ProposedShot,
        val loreHits: List<FrozenLoreHit>
    )

    /**
     * Streams ST multi-image planning: each closed `<image>...</image>` block is anchored,
     * `$角色名$`-expanded and handed to [onShotReady] immediately before the whole reply finishes.
     */
    suspend fun streamStDirectorChapter(
        runtime: NovelAiIllustrationRuntime,
        bookId: Long,
        chapterIndex: Int,
        selections: List<HostCharacterSelection>,
        schemeId: String,
        instruction: String,
        fullChapterAuthorized: Boolean,
        random: Random,
        flexibleAnchors: Boolean,
        isNsfw: Boolean? = null,
        maxFloorChars: Int = ChapterFloorSplitter.DEFAULT_MAX_FLOOR_CHARS,
        policy: IllustrationAutomationPolicy? = null,
        onShotReady: suspend (StreamedStShot) -> Unit
    ): List<StreamedStShot> = withContext(Dispatchers.IO) {
        val document = runtime.stDirectorPresets.activePreset() ?: error("请先导入并启用一个 ST 多图导演预设。")
        val effectiveNsfw = isNsfw ?: ChapterNsfwRoutingSupport.resolveChapterNsfwForBook(runtime, bookId, chapterIndex)
        val effectiveSchemeId = ChapterNsfwRoutingSupport.resolveChapterSchemeId(runtime, schemeId, effectiveNsfw)
        val current = runtime.contextForSelections(bookId, chapterIndex, fullChapterAuthorized, selections, isNsfw = effectiveNsfw)
        val (initialLedger, initialPrevLedger) = StDirectorFloorSupport.loadSanitizedLedgers(runtime, bookId, chapterIndex, effectiveNsfw)
        val body = current.body
        val readableEnd = current.readableEnd
        val shotLimit = resolveChapterShotLimit(
            runtime.executionSettings.current().maxShotsPerChapter,
            body.length,
            resolveEffectivePolicy(runtime, bookId, policy)
        )
        val totalCap = shotLimit ?: StImageReplyParser.MAX_IMAGES
        val loreSnapshot = runtime.augmentedLore(bookId, runtime.lore.snapshot(bookId))
        val selectedKeys = selections.map { it.characterKey }.toSet()
        fun describe(character: HostCharacter): String {
            val look = character.appearances.firstOrNull()?.let { it.natural.ifBlank { it.tags } }.orEmpty()
            return if (look.isBlank()) character.name else "${character.name}: $look"
        }
        val chosenOutfits = if (effectiveNsfw) emptyList() else selections.mapNotNull { sel -> sel.outfitId?.let { id -> current.outfits.firstOrNull { it.id == id } } }
        val enabledCharacters = current.characters.filter { it.key in selectedKeys }.map(::describe) +
            chosenOutfits.map { "服装·${it.name}: ${it.detail}" }
        val genericCharacters = current.characters.filter { it.key !in selectedKeys }.map(::describe)
        val genericOutfits = if (effectiveNsfw) emptyList() else current.outfits.map { "${it.name}: ${it.detail}" }
        val resolvedImg = runCatching { runtime.clients.imageGeneration(effectiveSchemeId) }.getOrNull()
        val isPixiv = resolvedImg?.settings?.provider == com.mozhi.reader.core.media.ImageApiProvider.PIXIV || resolvedImg?.client?.capabilities?.pixivTagSearch == true
        val effectiveInstruction = com.mozhi.reader.ai.client.PixivSearchPromptSupport.decorateInstructionIfPixiv(ChapterNsfwRoutingSupport.appendNsfwGuidance(instruction, effectiveNsfw), isPixiv, effectiveNsfw)
        val multilingual = isPixiv || resolvedImg?.client?.capabilities?.multilingual == true
        val floors = StDirectorFloorSupport.splitFloors(body, readableEnd, maxFloorChars)
        if (floors.isEmpty()) return@withContext emptyList()
        val emittedShots = ArrayList<StreamedStShot>()
        val emittedKeys = LinkedHashSet<String>()
        var emittedCount = 0
        var lastAnchorStart = -1
        var rollingPrevLedger = initialPrevLedger
        var rollingLedger = initialLedger
        var rollingTailContext = StDirectorFloorSupport.loadSanitizedPreviousTail(runtime, bookId, chapterIndex, effectiveNsfw)
        var latestLedgerToSave = ""
        for ((floorIndex, floor) in floors.withIndex()) {
            val remainingBudget = totalCap - emittedCount
            if (remainingBudget <= 0) break
            IllustrationLiveProgressStore.updateFloor(bookId, chapterIndex, floorIndex + 1, floors.size, effectiveNsfw)
            val floorShotLimit = StDirectorFloorSupport.allocateFloorShotLimit(
                shotLimit, floors.size, floorIndex, remainingBudget
            )
            val parserLimit = floorShotLimit ?: remainingBudget
            if (parserLimit <= 0) break
            val loreBundle = StDirectorFloorSupport.matchLore(loreSnapshot, floor.text)
            val variablesInput = StDirectorFloorSupport.buildFloorInput(
                sliceText = floor.text,
                contextTail = rollingTailContext,
                enabledCharacters = enabledCharacters,
                genericCharacters = genericCharacters,
                genericOutfits = genericOutfits,
                loreBundle = loreBundle,
                instruction = effectiveInstruction,
                floorShotLimit = floorShotLimit,
                prevLedger = rollingLedger,
                prevPrevLedger = rollingPrevLedger, pacingGuidance = StDirectorFloorSupport.pacingGuidanceFromCompositions(emittedShots.map { it.image.sceneComposition }, effectiveInstruction, selections.size >= 2)
            )
            val rendered = StPresetDirector.buildMessages(
                document, variablesInput, random,
                mergeAdjacent = true, mergeSystemUser = document.mergeSystemUser
            )
            val floorEmittedStart = emittedCount
            val emitQueue = Channel<StImageReplyParser.StParsedImage>(Channel.UNLIMITED)
            val floorLedger = try {
                coroutineScope {
                    val consumer = launch {
                        var cursor = maxOf(lastAnchorStart, floor.startOffset - 1)
                        for (parsed in emitQueue) {
                            val mappedBatch = StShotAnchorMapper.mapWithCursor(
                                body, chapterIndex, readableEnd, listOf(parsed),
                                flexible = flexibleAnchors,
                                initialLastStart = cursor,
                                streamingOrder = true
                            )
                            cursor = mappedBatch.lastStart
                            lastAnchorStart = maxOf(lastAnchorStart, cursor)
                            val mapped = mappedBatch.shots
                            val mappedShot = mapped.firstOrNull() ?: continue
                            val proposal = StShotAnchorMapper.proposedShots(mapped).firstOrNull() ?: continue
                            val rawSnap = StDirectorSnapshot(document.id, document.name, listOf(parsed.toDirectorImage()), loreHits = loreBundle.frozenHits)
                            val preDna = ChapterWardrobeAndDnaSupport.preResolveEnglishAppearances(runtime, bookId, current.characters, selections, multilingual)
                            val wardrobeMap = ChapterWardrobeAndDnaSupport.resolveWardrobeFallbacks(runtime, bookId, chapterIndex, current.characters, selections, mappedShot.passage.text, current.chapterTitle, effectiveNsfw, multilingual)
                            val expandedImage = expandDollarMarkers(rawSnap, current.characters, current.outfits, selections, multilingual, effectiveNsfw, preDna, wardrobeMap).images.first()
                            val streamed = StreamedStShot(document.id, document.name, expandedImage, mappedShot.passage, proposal, loreBundle.frozenHits)
                            emittedShots += streamed
                            onShotReady(streamed)
                        }
                    }
                    var parser = StreamingStImageParser(maxImages = parserLimit) { _, _ -> }
                    val raw = runtime.promptResolver.runWithContentFilterFallback(isNsfw = effectiveNsfw, role = ModelRole.IMAGE_PROMPT) { chat ->
                        ChatStreamSupport.chatStreamingWithRetry(
                            client = chat.client,
                            messages = UncensoredPromptBudgetGuard.fitIfUncensored(runtime.promptResolver, chat, rendered.messages),
                            options = chat.options.copy(reasoning = null),
                            onAttemptStart = {
                                var seenInAttempt = 0
                                parser = StreamingStImageParser(maxImages = parserLimit) { image, _ ->
                                    val key = normalizedStreamShotKey(image.regex, image.sceneComposition, seenInAttempt)
                                    seenInAttempt++
                                    if (emittedCount < totalCap && (emittedCount - floorEmittedStart) < parserLimit && emittedKeys.add(key)) {
                                        emittedCount++
                                        emitQueue.trySend(image)
                                    }
                                }
                            },
                            onTextDelta = { delta -> parser.feed(delta) },
                            isTruncatedReply = { !StImageReplyParser.isCompleteImagesReply(it) && parser.closedImageCount == 0 }
                        )
                    }
                    parser.finish()
                    val extractedLedger = if (emittedCount == floorEmittedStart) {
                        AsyncStatusReplyGuard.requireNotStatusReply(raw, "ST 导演回复")
                        val parsed = StImageReplyParser.parse(raw, parserLimit)
                        parsed.images.forEachIndexed { idx, image ->
                            val key = normalizedStreamShotKey(image.regex, image.sceneComposition, idx)
                            if (emittedCount < totalCap && (emittedCount - floorEmittedStart) < parserLimit && emittedKeys.add(key)) {
                                emittedCount++
                                emitQueue.trySend(image)
                            }
                        }
                        parsed.ledger
                    } else {
                        parser.extractLedger()
                    }
                    emitQueue.close()
                    consumer.join()
                    extractedLedger
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (missing: UncensoredModelUnavailableException) {
                throw missing
            } catch (error: Exception) {
                if (floors.size > 1 && emittedShots.isNotEmpty()) {
                    runCatching { android.util.Log.w("StDirectorHost", "Skipping failed slice ${floorIndex + 1}/${floors.size}: ${error.message}") }
                    rollingTailContext = StDirectorFloorSupport.nextTailContext(floor.text)
                    continue
                }
                throw error
            }
            if (floorLedger.isNotBlank()) {
                rollingPrevLedger = rollingLedger
                rollingLedger = floorLedger
                latestLedgerToSave = floorLedger
            }
            rollingTailContext = StDirectorFloorSupport.nextTailContext(floor.text)
        }
        if (latestLedgerToSave.isNotBlank()) runtime.chapterLedgers.save(bookId, chapterIndex, latestLedgerToSave)
        emittedShots
    }

    internal fun normalizedStreamShotKey(anchor: String, scene: String, fallbackIndex: Int): String {
        val normAnchor = normalizeStreamKeyPart(anchor)
        val normScene = normalizeStreamKeyPart(scene)
        return if (normAnchor.isBlank() && normScene.isBlank()) "idx:$fallbackIndex"
        else "$normAnchor|$normScene"
    }

    private fun normalizeStreamKeyPart(raw: String): String =
        raw.lowercase().replace(Regex("[\\s\\p{Punct}\\p{IsPunctuation}]+"), " ").trim()

    suspend fun startStDirectorChapter(
        runtime: NovelAiIllustrationRuntime,
        bookId: Long,
        chapterIndex: Int,
        selections: List<HostCharacterSelection>,
        schemeId: String,
        instruction: String,
        fullChapterAuthorized: Boolean,
        random: Random,
        flexibleAnchors: Boolean,
        isNsfw: Boolean? = null,
        maxFloorChars: Int = ChapterFloorSplitter.DEFAULT_MAX_FLOOR_CHARS,
        policy: IllustrationAutomationPolicy? = null
    ): GenerationSession = withContext(Dispatchers.IO) {
        val document = runtime.stDirectorPresets.activePreset() ?: error("请先导入并启用一个 ST 多图导演预设。")
        val effectiveNsfw = isNsfw ?: ChapterNsfwRoutingSupport.resolveChapterNsfwForBook(runtime, bookId, chapterIndex)
        val effectiveSchemeId = ChapterNsfwRoutingSupport.resolveChapterSchemeId(runtime, schemeId, effectiveNsfw)
        val current = runtime.contextForSelections(bookId, chapterIndex, fullChapterAuthorized, selections, isNsfw = effectiveNsfw)
        val (initialLedger, initialPrevLedger) = StDirectorFloorSupport.loadSanitizedLedgers(runtime, bookId, chapterIndex, effectiveNsfw)
        val body = current.body
        val readableEnd = current.readableEnd
        val shotLimit = resolveChapterShotLimit(
            runtime.executionSettings.current().maxShotsPerChapter,
            body.length,
            resolveEffectivePolicy(runtime, bookId, policy)
        )
        val totalCap = shotLimit ?: StImageReplyParser.MAX_IMAGES
        val loreSnapshot = runtime.augmentedLore(bookId, runtime.lore.snapshot(bookId))
        val selectedKeys = selections.map { it.characterKey }.toSet()
        fun describe(character: HostCharacter): String {
            val look = character.appearances.firstOrNull()?.let { it.natural.ifBlank { it.tags } }.orEmpty()
            return if (look.isBlank()) character.name else "${character.name}: $look"
        }
        val chosenOutfits = if (effectiveNsfw) emptyList() else selections.mapNotNull { sel -> sel.outfitId?.let { id -> current.outfits.firstOrNull { it.id == id } } }
        val enabledCharacters = current.characters.filter { it.key in selectedKeys }.map(::describe) +
            chosenOutfits.map { "服装·${it.name}: ${it.detail}" }
        val genericCharacters = current.characters.filter { it.key !in selectedKeys }.map(::describe)
        val genericOutfits = if (effectiveNsfw) emptyList() else current.outfits.map { "${it.name}: ${it.detail}" }
        val resolvedImg = runCatching { runtime.clients.imageGeneration(effectiveSchemeId) }.getOrNull()
        val isPixiv = resolvedImg?.settings?.provider == com.mozhi.reader.core.media.ImageApiProvider.PIXIV || resolvedImg?.client?.capabilities?.pixivTagSearch == true
        val effectiveInstruction = com.mozhi.reader.ai.client.PixivSearchPromptSupport.decorateInstructionIfPixiv(ChapterNsfwRoutingSupport.appendNsfwGuidance(instruction, effectiveNsfw), isPixiv, effectiveNsfw)
        val floors = StDirectorFloorSupport.splitFloors(body, readableEnd, maxFloorChars)
        val allImages = ArrayList<StDirectorImage>()
        val allPassages = ArrayList<SelectedPassage>()
        val allProposals = ArrayList<ProposedShot>()
        var mergedLoreHits = emptyList<FrozenLoreHit>()
        var lastAnchorStart = -1
        var rollingPrevLedger = initialPrevLedger
        var rollingLedger = initialLedger
        var rollingTailContext = StDirectorFloorSupport.loadSanitizedPreviousTail(runtime, bookId, chapterIndex, effectiveNsfw)
        var latestLedgerToSave = ""
        for ((floorIndex, floor) in floors.withIndex()) {
            val remainingBudget = totalCap - allPassages.size
            if (remainingBudget <= 0) break
            val floorShotLimit = StDirectorFloorSupport.allocateFloorShotLimit(
                shotLimit, floors.size, floorIndex, remainingBudget
            )
            val floorCap = floorShotLimit ?: remainingBudget
            if (floorCap <= 0) break
            val loreBundle = StDirectorFloorSupport.matchLore(loreSnapshot, floor.text)
            val variablesInput = StDirectorFloorSupport.buildFloorInput(
                sliceText = floor.text,
                contextTail = rollingTailContext,
                enabledCharacters = enabledCharacters,
                genericCharacters = genericCharacters,
                genericOutfits = genericOutfits,
                loreBundle = loreBundle,
                instruction = effectiveInstruction,
                floorShotLimit = floorShotLimit,
                prevLedger = rollingLedger,
                prevPrevLedger = rollingPrevLedger, pacingGuidance = StDirectorFloorSupport.pacingGuidanceFromCompositions(allImages.map { it.sceneComposition }, effectiveInstruction, selections.size >= 2)
            )
            val rendered = StPresetDirector.buildMessages(
                document, variablesInput, random,
                mergeAdjacent = true, mergeSystemUser = document.mergeSystemUser
            )
            try {
                val raw = runtime.promptResolver.runWithContentFilterFallback(isNsfw = effectiveNsfw, role = ModelRole.IMAGE_PROMPT) { chat ->
                    ChatStreamSupport.chatStreamingWithRetry(
                        client = chat.client,
                        messages = UncensoredPromptBudgetGuard.fitIfUncensored(runtime.promptResolver, chat, rendered.messages),
                        options = chat.options.copy(reasoning = null),
                        isTruncatedReply = { !StImageReplyParser.isCompleteImagesReply(it) }
                    )
                }
                AsyncStatusReplyGuard.requireNotStatusReply(raw, "ST 导演回复")
                if (floors.size == 1) {
                    val outcome = StPresetDirector.parseOutcome(
                        document, raw, body, chapterIndex, readableEnd, loreBundle.frozenHits, flexibleAnchors,
                        maxImages = floorCap
                    )
                    mergedLoreHits = outcome.snapshot.loreHits
                    allImages += outcome.snapshot.images
                    allPassages += outcome.passages
                    allProposals += outcome.proposals
                    if (outcome.ledger.isNotBlank()) latestLedgerToSave = outcome.ledger
                } else {
                    val parsed = StImageReplyParser.parse(raw, floorCap)
                    val mappedBatch = StShotAnchorMapper.mapWithCursor(
                        body, chapterIndex, readableEnd, parsed.images,
                        flexible = flexibleAnchors,
                        initialLastStart = maxOf(lastAnchorStart, floor.startOffset - 1),
                        streamingOrder = true
                    )
                    lastAnchorStart = maxOf(lastAnchorStart, mappedBatch.lastStart)
                    val baseOrder = allPassages.size
                    mappedBatch.shots.forEachIndexed { localIdx, mappedShot ->
                        val globalOrder = baseOrder + localIdx
                        val passageId = "st-img-$globalOrder"
                        val normalizedPassage = mappedShot.passage.copy(id = passageId)
                        val proposal = StShotAnchorMapper.proposedShots(listOf(mappedShot)).first()
                            .copy(passageIds = listOf(passageId))
                        allImages += mappedShot.image.toDirectorImage().copy(order = globalOrder)
                        allPassages += normalizedPassage
                        allProposals += proposal
                    }
                    mergedLoreHits = StDirectorFloorSupport.mergeFrozenLoreHits(mergedLoreHits, loreBundle.frozenHits)
                    if (parsed.ledger.isNotBlank()) {
                        rollingPrevLedger = rollingLedger
                        rollingLedger = parsed.ledger
                        latestLedgerToSave = parsed.ledger
                    }
                    rollingTailContext = StDirectorFloorSupport.nextTailContext(floor.text)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (missing: UncensoredModelUnavailableException) {
                throw missing
            } catch (error: Exception) {
                if (floors.size > 1 && allPassages.isNotEmpty()) {
                    runCatching { android.util.Log.w("StDirectorHost", "Skipping failed slice ${floorIndex + 1}/${floors.size}: ${error.message}") }
                    rollingTailContext = StDirectorFloorSupport.nextTailContext(floor.text)
                    continue
                }
                throw error
            }
        }
        if (floors.size > 1) require(allPassages.isNotEmpty()) { "ST 导演未返回可用分镜。" }
        runtime.chapterLedgers.save(bookId, chapterIndex, latestLedgerToSave)
        val multilingual = isPixiv || resolvedImg?.client?.capabilities?.multilingual == true
        val rawSnapshot = StDirectorSnapshot(document.id, document.name, allImages, loreHits = mergedLoreHits)
        val preDna = ChapterWardrobeAndDnaSupport.preResolveEnglishAppearances(runtime, bookId, current.characters, selections, multilingual)
        val wardrobeMap = ChapterWardrobeAndDnaSupport.resolveWardrobeFallbacks(runtime, bookId, chapterIndex, current.characters, selections, allPassages.joinToString("\n") { it.text }, current.chapterTitle, effectiveNsfw, multilingual)
        val expanded = expandDollarMarkers(rawSnapshot, current.characters, current.outfits, selections, multilingual, effectiveNsfw, preDna, wardrobeMap)
        val base = ChapterNsfwRoutingSupport.applyNsfwSnapshot(
            runtime.snapshot(
                bookId, chapterIndex, allPassages, selections, effectiveSchemeId,
                effectiveInstruction, fullChapterAuthorized
            ),
            effectiveNsfw
        )
        val input = base.copy(stDirector = expanded)
        val windows = allPassages.map { passage -> LoreMatcher.windowBefore(body, passage.startOffset, readableEnd) }
        runtime.sessions.create(input, allProposals.map { it.passageIds }, allProposals, windows)
    }

    private suspend fun resolveEffectivePolicy(
        runtime: NovelAiIllustrationRuntime,
        bookId: Long,
        explicit: IllustrationAutomationPolicy?
    ): IllustrationAutomationPolicy = explicit ?: runCatching {
        IllustrationAutomationRepository(runtime.database.illustrationAutomationDao()).policy(bookId)
    }.getOrDefault(IllustrationAutomationPolicy())

    /** 读取上一章末尾约 800 字作为 `{{上下文}}`；第 0 章或读取失败时返回空串。 */
    suspend fun previousChapterTail(
        runtime: NovelAiIllustrationRuntime,
        bookId: Long,
        chapterIndex: Int,
        limit: Int = 800
    ): String {
        if (chapterIndex <= 0) return ""
        val previous = runtime.library.getChapter(bookId, chapterIndex - 1) ?: return ""
        val text = runCatching { runtime.library.readChapterTextStrict(bookId, previous) }
            .getOrNull().orEmpty().trim()
        if (text.isEmpty()) return ""
        if (text.length <= limit) return text
        return tailAtParagraphBoundary(text.takeLast(limit))
    }

    internal fun tailAtParagraphBoundary(tail: String): String {
        val trimmed = tail.trim()
        if (trimmed.length < 40) return trimmed
        val newline = trimmed.indexOf('\n')
        if (newline in 1 until trimmed.length - 20) return trimmed.substring(newline + 1).trim()
        return trimmed
    }

    internal fun expandDollarMarkers(
        snapshot: StDirectorSnapshot,
        characters: List<HostCharacter>,
        outfits: List<HostOutfit>,
        selections: List<HostCharacterSelection>,
        multilingual: Boolean = false,
        isNsfw: Boolean = false,
        preResolvedAppearances: Map<String, String> = emptyMap(),
        wardrobeFallbacks: Map<String, String> = emptyMap()
    ): StDirectorSnapshot {
        if (snapshot.images.isEmpty()) return snapshot
        val characterMap = linkedMapOf<String, String>()
        characters.forEach { character ->
            val selectedAppearanceId = selections.firstOrNull { it.characterKey == character.key }?.appearanceId
            val look = character.appearances.firstOrNull { it.id == selectedAppearanceId }
                ?: character.appearances.firstOrNull()
            val rawAppearance = look?.let {
                if (multilingual) it.natural.ifBlank { it.tags }
                else it.tags.trim().takeIf { tags -> tags.isNotBlank() && !tags.containsHan() }
                    ?: preResolvedAppearances[character.key]?.trim().takeIf { res -> !res.isNullOrBlank() && !res.containsHan() }
                    ?: it.natural.trim().takeUnless { nat -> nat.containsHan() }
                    ?: ""
            }.orEmpty().trim()
            val appearance = if (isNsfw) {
                NsfwPromptSanitizer.stripWardrobeTokens(rawAppearance, tags = !multilingual && !rawAppearance.containsHan())
            } else rawAppearance
            if (appearance.isNotEmpty()) {
                character.name.trim().takeIf(String::isNotEmpty)?.let { characterMap[it] = appearance }
                character.key.trim().takeIf(String::isNotEmpty)?.let { characterMap[it] = appearance }
                character.aliases.map(String::trim).filter(String::isNotEmpty).forEach { characterMap.putIfAbsent(it, appearance) }
            }
        }
        val outfitMap = linkedMapOf<String, String>()
        if (!isNsfw) {
            outfits.forEach { outfit ->
                val detail = ChapterWardrobeAndDnaSupport.resolveOutfitEnglishPrompt(outfit, multilingual)
                if (detail.isNotEmpty()) {
                    outfit.name.trim().takeIf(String::isNotEmpty)?.let { outfitMap[it] = detail }
                    outfit.id.trim().takeIf(String::isNotEmpty)?.let { outfitMap[it] = detail }
                }
            }
            wardrobeFallbacks.forEach { (charKey, fallback) ->
                fallback.trim().takeIf(String::isNotEmpty)?.let { outfitMap.putIfAbsent(charKey.trim(), it) }
            }
        }
        val macroWarnings = mutableListOf<String>()
        return snapshot.copy(
            images = snapshot.images.map { image ->
                val searchBlob = buildString {
                    append(image.regex).append('\n')
                    append(image.sceneComposition).append('\n')
                    image.characters.forEach { append(it.prompt).append('\n') }
                }
                val matchedKeys = characters.filter { ch ->
                    val tokens = (listOf(ch.name, ch.key) + ch.aliases)
                        .map { it.trim() }.filter { it.isNotEmpty() }
                    tokens.any { token -> searchBlob.contains(token, ignoreCase = true) }
                }.map { it.key }.distinct()
                val resolved = image.characters.isEmpty() || matchedKeys.isNotEmpty()
                image.copy(
                    sceneComposition = StChatu8Compat.expandDollarPlaceholders(
                        image.sceneComposition, characterMap, outfitMap, macroWarnings
                    ),
                    characters = image.characters.map { character ->
                        character.copy(prompt = StChatu8Compat.expandDollarPlaceholders(
                            character.prompt, characterMap, outfitMap, macroWarnings
                        ))
                    },
                    characterKeys = if (matchedKeys.isNotEmpty()) matchedKeys else image.characterKeys,
                    characterKeysResolved = image.characterKeysResolved || resolved
                )
            }
        ).let { expanded ->
            expanded.copy(warnings = (snapshot.warnings + macroWarnings).distinct())
        }
    }
}
