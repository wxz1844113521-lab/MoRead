package com.mozhi.reader.ai.novel

import android.content.Context
import androidx.room.withTransaction
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.core.library.*
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImagePurpose
import com.mozhi.reader.core.media.aspectRatioOptions
import com.mozhi.reader.core.media.resolutionOptions
import com.mozhi.reader.core.novel.*
import com.mozhi.reader.core.retrieval.ReadingScope
import com.mozhi.reader.core.speech.TtsSettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

@Singleton
class NovelWorkbenchRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: MoReadDatabase,
    private val library: LibraryRepository,
    private val director: NovelMarkDirector,
    private val illustrations: IllustrationRepository,
    private val consistency: ImageConsistencyRepository,
    private val audiobook: AudiobookRepository,
    private val media: AiMediaGenerationService,
    private val imageSettings: ImageApiSettingsStore,
    private val channels: ImageGenerationChannelResolver,
    private val ttsSettings: TtsSettingsStore
) {
    val dao get() = database.novelWorkbenchDao()
    private val edits = Mutex()
    private val activeBooks = mutableSetOf<Long>()
    private val activeGuard = Mutex()
    private data class WorkbenchLaneRoute(val automaticRouting: Boolean, val channel: ImageGenerationChannel?)
    private fun now() = System.currentTimeMillis()
    private fun text(id: Int) = context.getString(id)

    suspend fun drafts(tasks: List<NovelWorkbenchTaskEntity>): List<GenerationPlanItem> = tasks.map { task ->
        val preferenceDao = database.workbenchRefinementDao()
        var bookDefault = preferenceDao.preference(task.bookId, "BOOK")
        if (bookDefault == null) {
            val config = imageSettings.current()
            val draft = GenerationDraft("", "", config.negativePrompt, config.activePresetId, size = config.effectiveSize, aspectRatio = config.aspectRatio, resolution = config.resolution, assetOrientedSize = true,
                automaticRouting = imageSettings.currentGenerationDispatchSettings().enabled)
            bookDefault = GenerationPreferenceEntity(task.bookId, "BOOK", ImageRecipeCodec.json.encodeToString(GenerationDraft.serializer(), draft))
            preferenceDao.savePreference(bookDefault)
        }
        val typeDefault = preferenceDao.preference(task.bookId, task.kind)
        val saved = typeDefault ?: bookDefault
        val defaults = runCatching { ImageRecipeCodec.json.decodeFromString<GenerationDraft>(saved.draftJson) }.getOrNull()
        val recipe = ImageRecipeCodec.decode(task.recipeJson)
        val selected = channels.resolveOne(recipe?.generationChannelPresetId ?: defaults?.presetId)
        val cfg = selected?.resolved?.settings
        val positive = recipe?.let { RecipeAssembler.assemble(it, selected?.resolved?.client?.capabilities ?: ImageCapabilities()).prompt }
            ?: listOf(consistency.style(task.bookId).natural, cfg?.positivePrompt.orEmpty(), task.prompt).filter(String::isNotBlank).joinToString(", ")
        val assetOriented = defaults?.assetOrientedSize == true && typeDefault == null
        val defaultSize = if (assetOriented && cfg != null) {
            (if (com.mozhi.reader.core.media.isNovelAiDialectModel(cfg.model)) com.mozhi.reader.core.media.ImageApiProvider.NOVELAI else cfg.provider).workbenchAssetSize(task.kind)
        } else defaults?.size.orEmpty()
        val configuredSize = recipe?.size ?: defaultSize
        val initialSize = if (cfg != null && cfg.provider in setOf(com.mozhi.reader.core.media.ImageApiProvider.OPENAI_IMAGES, com.mozhi.reader.core.media.ImageApiProvider.OPENAI_CHAT) && !com.mozhi.reader.core.media.isNovelAiDialectModel(cfg.model) && cfg.workbenchSize(configuredSize).isBlank()) {
            if (task.kind.startsWith("SPRITE")) "1024x1536" else "1536x1024"
        } else null
        GenerationPlanItem(task, GenerationDraft(task.id, positive,
            recipe?.style?.negative ?: defaults?.negative.orEmpty(), recipe?.generationChannelPresetId ?: defaults?.presetId,
            size = initialSize ?: configuredSize.takeIf(String::isNotBlank)
                ?: if (task.kind.startsWith("SPRITE")) "832x1216" else "1216x832",
            seed = recipe?.seed, aspectRatio = recipe?.generation?.aspectRatio
                ?: if (assetOriented && cfg != null) cfg.provider.workbenchAssetRatio(task.kind) else defaults?.aspectRatio.orEmpty(), resolution = recipe?.generation?.resolution ?: defaults?.resolution.orEmpty(), knownHistory = task.sourceTaskId.isBlank() || recipe != null,
            original = task.sourceTaskId.removePrefix("image:").toLongOrNull()?.let { id ->
                val image = database.illustrationDao().get(id)
                image?.let { HistoricalImageParameters.read(it.imagePath) }
                    ?: HistoricalImageParameters.fromRecipe(recipe)
            }, automaticRouting = recipe == null && (defaults?.automaticRouting ?: imageSettings.currentGenerationDispatchSettings().enabled),
            nsfw = recipe?.nsfw ?: defaults?.nsfw ?: false))
    }

    suspend fun generationChannel(presetId: String?) = channels.resolveOne(presetId)

    suspend fun saveDefault(bookId: Long, type: String, draft: GenerationDraft) {
        database.workbenchRefinementDao().savePreference(GenerationPreferenceEntity(bookId, type,
            ImageRecipeCodec.json.encodeToString(GenerationDraft.serializer(), draft.copy(taskId = "", positive = "", count = 1, original = null, assetOrientedSize = false))))
    }

    suspend fun submit(items: List<GenerationPlanItem>, billingConfirmed: Boolean) = edits.withLock {
        val submissions = mutableListOf<NovelWorkbenchTaskEntity>()
        val rotation = ImageChannelRotation()
        val batch = UUID.randomUUID().toString()
        for ((task, draft) in items.filterNot { it.draft.skipped }) {
            if (dao.task(task.id) != null) continue // duplicate tap cannot submit a second time
            require(draft.positive.isNotBlank() && draft.positive.length <= 12_000 && draft.negative.length <= 12_000)
            require(library.bookTextRevision(task.bookId) == task.sourceRevision) { text(R.string.wb_source_changed) }
            // The selected SFW preset can still identify the prompt dialect even when it is
            // not authorized to execute an NSFW request. Candidate authorization is separate.
            val selectedForPrompt = channels.resolveOne(draft.presetId)
            val selected = if (draft.automaticRouting == true) selectedForPrompt else
                channels.resolveOne(draft.presetId, ImageGenerationChannelRequirements(nsfw = draft.nsfw))
            if (draft.automaticRouting == true) {
                require('$' !in draft.positive && '$' !in draft.negative) { text(R.string.wb_expand_macros) }
                val historical = ImageRecipeCodec.decode(task.recipeJson)
                for (slot in 0 until draft.count.coerceIn(1, 8)) {
                    var request = automaticGenerationPlan(task, draft, historical, selectedForPrompt,
                        imageSettings.currentGenerationDispatchSettings(), channels, rotation, slot, billingConfirmed, ::text)
                    val versions = if (request.recipe.references.isEmpty()) emptyMap() else consistency.referenceVersions(request.recipe)
                    request = request.copy(referenceVersions = versions)
                    submissions += task.copy(id = if (slot == 0) task.id else "${task.id}:$slot", prompt = draft.positive,
                        status = if (database.workbenchRefinementDao().paused(task.bookId) == true) "PAUSED" else "PENDING",
                        recipeJson = request.recipe.encode(), requestSnapshotJson = request.encode(), batchId = batch,
                        channelName = request.channels[request.channelSlot % request.channels.size].name,
                        candidateJson = "", illustrationId = null, error = "", updatedAt = now())
                }
                continue
            }
            requireNotNull(selected) { text(R.string.wb_channel_missing) }
            val allowed = if (draft.allowedPresetIds.isEmpty()) listOf(selected) else draft.allowedPresetIds.map { id ->
                channels.resolveOne(id, ImageGenerationChannelRequirements(nsfw = draft.nsfw)) ?: error(text(R.string.wb_channel_missing))
            }
            require(allowed.all { it.resolved.label == selected.resolved.label }) { text(R.string.wb_exact_model_required) }
            val caps = selected.resolved.client.capabilities
            require(caps.multilingual || (draft.positive + draft.negative).none { it in '\u3400'..'\u9FFF' }) { text(R.string.wb_english_required) }
            require('$' !in draft.positive && '$' !in draft.negative) { text(R.string.wb_expand_macros) }
            val cfg = (selected.resolved.settings ?: imageSettings.current()).let { it.copy(aspectRatio = draft.aspectRatio.ifBlank { it.aspectRatio }, resolution = draft.resolution.ifBlank { it.resolution }) }
            val effectiveSize = cfg.workbenchSize(draft.size)
            require(cfg.provider in setOf(com.mozhi.reader.core.media.ImageApiProvider.GEMINI, com.mozhi.reader.core.media.ImageApiProvider.GROK) || effectiveSize.isNotBlank()) { text(R.string.wb_size_invalid) }
            require(cfg.aspectRatio.isBlank() || cfg.aspectRatio in cfg.provider.aspectRatioOptions()) { text(R.string.wb_size_invalid) }
            require(cfg.resolution.isBlank() || cfg.resolution in cfg.provider.resolutionOptions()) { text(R.string.wb_size_invalid) }
            val decision = cfg.billingDecision(effectiveSize)
            require(!decision.requiresManualConfirmation || billingConfirmed) { text(R.string.wb_confirm_cost) }
            val historical = ImageRecipeCodec.decode(task.recipeJson)
            for (slot in 0 until draft.count.coerceIn(1, 8)) {
                val recipe = (historical ?: ImageRecipe()).copy(cast = emptyList(),
                    style = (historical?.style ?: StyleSpec()).copy(negative = draft.negative),
                    promptOverride = draft.positive.trim(), seed = if (caps.seed) ((draft.seed ?: kotlin.random.Random.nextLong(0x1_0000_0000L)) + slot) and 0xFFFFFFFFL else null,
                    size = decision.effectiveSize, backend = selected.resolved.label,
                    generationChannelPresetId = selected.presetId, exactRequest = true, generationChannelBound = true,
                    generationChannelConfigHash = "",
                    generation = RecipeGenerationParameters(decision.effectiveSteps, cfg.sampler, cfg.scale,
                        cfg.aspectRatio.takeIf(String::isNotBlank), cfg.resolution.takeIf(String::isNotBlank)),
                    referenceVersions = historical?.takeIf { it.references.isNotEmpty() }?.let { consistency.referenceVersions(it) }.orEmpty(),
                    purpose = com.mozhi.reader.core.media.ImagePurpose.fromTask(task.kind), nsfw = draft.nsfw,
                    automaticRouting = false)
                require(allowed.all { lane -> lane.resolved.client.capabilities.let {
                    it.maxReferences >= recipe.references.size &&
                        it.maxCharacterReferences >= recipe.references.count { ref -> ref.kind == ReferenceKind.CHARACTER } &&
                        (it.multilingual || (draft.positive + draft.negative).none { char -> char in '\u3400'..'\u9FFF' }) &&
                        (recipe.seed == null || it.seed)
                } }) { text(R.string.wb_exact_model_required) }
                val request = GenerationRequestSnapshot(recipe,
                    allowed.map { GenerationChannelSnapshot(it.presetId, it.name, it.resolved.label, it.configurationHash()) },
                    decision.effectiveSteps, cfg.sampler, cfg.scale, cfg.aspectRatio, cfg.resolution, billingConfirmed,
                    referenceVersions = if (recipe.references.isEmpty()) emptyMap() else consistency.referenceVersions(recipe), channelSlot = rotation.nextSlot(allowed))
                submissions += task.copy(id = if (slot == 0) task.id else "${task.id}:$slot", prompt = draft.positive,
                    status = if (database.workbenchRefinementDao().paused(task.bookId) == true) "PAUSED" else "PENDING",
                    recipeJson = recipe.encode(), requestSnapshotJson = request.encode(), batchId = batch,
                    channelName = allowed.joinToString { it.name }, candidateJson = "", illustrationId = null, error = "", updatedAt = now())
            }
        }
        database.withTransaction { submissions.forEach { dao.saveTask(it) } }
        submissions.map { it.bookId }.distinct().forEach { if (database.workbenchRefinementDao().paused(it) != true) NovelWorkbenchWorker.enqueue(context, it) }
    }

    suspend fun regenerate(imageId: Long): NovelWorkbenchTaskEntity {
        val image = database.illustrationDao().get(imageId) ?: error(text(R.string.wb_candidate_missing))
        val uses = database.workbenchRefinementDao().uses(image.bookId).filter { it.illustrationId == imageId }
        val use = uses.firstOrNull { it.current } ?: uses.firstOrNull()
        val doneTask = if (use == null) dao.tasks(image.bookId).firstOrNull { it.illustrationId == imageId } else null
        val recipe = ImageRecipeCodec.decode(image.recipeJson) ?: runCatching {
            ImageRecipeCodec.decode(java.io.File("${image.imagePath}.recipe.json").readText())
        }.getOrNull() ?: HistoricalImageParameters.read(image.imagePath)?.recipe()
        return NovelWorkbenchTaskEntity(UUID.randomUUID().toString(), image.bookId, use?.chapterIndex ?: doneTask?.chapterIndex ?: image.chapterIndex ?: 0,
            use?.purpose ?: doneTask?.kind ?: "INLINE",
            use?.characterKey?.takeIf(String::isNotBlank) ?: use?.useKey?.substringAfter(':') ?: doneTask?.assetKey ?: image.id.toString(),
            image.displayName.ifBlank { context.getString(R.string.wb_image_fallback, image.id) }, image.prompt, image.sourceText, use?.charOffset ?: doneTask?.charOffset ?: image.charOffset ?: 0,
            sourceRevision = library.bookTextRevision(image.bookId), recipeJson = recipe?.encode().orEmpty(),
            sourceTaskId = "image:$imageId", createdAt = now(), updatedAt = now())
    }

    suspend fun switchCharacterPortrait(bookId: Long, characterKey: String, illustrationId: Long) = edits.withLock {
        val image = database.illustrationDao().get(illustrationId)?.takeIf { it.bookId == bookId }
            ?: error(text(R.string.wb_candidate_missing))
        require(dao.characters(bookId).any { it.characterKey == characterKey }) { text(R.string.wb_character_missing) }
        val library = buildCharacterPortraitLibrary(characterKey, database.illustrationDao().getForBook(bookId),
            database.workbenchRefinementDao().uses(bookId), database.novelStageDao().getAssets(bookId), dao.tasks(bookId))
        require(library.saved.any { it.image.id == illustrationId }) { text(R.string.wb_candidate_missing) }
        withContext(NonCancellable) {
            database.withTransaction {
                val useKey = "SPRITE:$characterKey"
                database.workbenchRefinementDao().retireUse(bookId, useKey)
                database.workbenchRefinementDao().saveUse(IllustrationUseEntity(
                    bookId = bookId, useKey = useKey, illustrationId = image.id, chapterIndex = null,
                    charOffset = 0, anchorJson = image.textAnchorJson, purpose = "SPRITE",
                    characterKey = characterKey, current = true, updatedAt = now()
                ))
                database.novelStageDao().saveAsset(StageArtAssetEntity(
                    bookId = bookId, kind = "SPRITE", name = characterKey,
                    illustrationId = image.id, prompt = image.prompt, createdAt = now()
                ))
                reconcileStageUses(bookId)
            }
        }
    }

    suspend fun deleteImage(image: IllustrationEntity) = edits.withLock {
        withContext(NonCancellable) {
            illustrations.delete(image, confirmedUses = true)
            database.withTransaction {
                database.novelStageDao().getAssets(image.bookId)
                    .filter { it.illustrationId == image.id }
                    .forEach { database.novelStageDao().deleteAsset(image.bookId, it.kind, it.name) }
                database.novelStageDao().observeMarks(image.bookId).first()
                    .filter { it.cgIllustrationId == image.id }
                    .forEach { database.novelStageDao().saveMark(it.copy(cgIllustrationId = null)) }
            }
        }
    }

    suspend fun clearHistory(bookId: Long) = edits.withLock { dao.clearHistory(bookId) }
    suspend fun unlink(use: IllustrationUseEntity) = edits.withLock {
        // Keep an inactive relation so legacy chapter fields cannot resurrect the removed use.
        database.withTransaction {
            database.workbenchRefinementDao().saveUse(use.copy(current = false, updatedAt = now()))
            if (use.purpose == "CG" && use.chapterIndex != null) {
                val mark = database.novelStageDao().getMark(use.bookId, use.chapterIndex)
                if (mark?.cgIllustrationId == use.illustrationId) database.novelStageDao().saveMark(mark.copy(cgIllustrationId = null))
            }
        }
    }

    suspend fun linkImage(imageId: Long, chapter: Int, purpose: String = "INLINE", offset: Int = 0) = edits.withLock {
        val image = database.illustrationDao().get(imageId) ?: return@withLock
        val previous = database.workbenchRefinementDao().uses(image.bookId).firstOrNull { it.illustrationId == image.id && it.purpose in setOf("SPRITE", "SPRITE_OUTFIT", "BACKGROUND") }
        val actualPurpose = previous?.purpose ?: purpose
        val key = previous?.useKey?.substringBefore(":chapter:")?.let { "$it:chapter:$chapter" } ?: "$purpose:$chapter:$offset"
        database.withTransaction {
            database.workbenchRefinementDao().retireUse(image.bookId, key)
            database.workbenchRefinementDao().saveUse(IllustrationUseEntity(image.bookId, key, imageId, chapter, offset,
                image.textAnchorJson, actualPurpose, previous?.characterKey.orEmpty(), true, now()))
        }
    }

    suspend fun backfillUses(bookId: Long) {
        val existing = database.workbenchRefinementDao().uses(bookId)
        val cgMarks = database.novelStageDao().observeMarks(bookId).first().filter { it.cgIllustrationId != null }
        for (mark in cgMarks) {
            val image = database.illustrationDao().get(mark.cgIllustrationId!!) ?: continue
            val key = "CG:${mark.chapterIndex}"
            if (existing.none { it.useKey == key && it.illustrationId == image.id }) {
                database.workbenchRefinementDao().saveUse(IllustrationUseEntity(bookId, key, image.id,
                    mark.chapterIndex, image.charOffset ?: 0, image.textAnchorJson, "CG", "", true, mark.updatedAt))
            }
        }
        val cgIds = cgMarks.mapNotNull { it.cgIllustrationId }.toSet()
        database.illustrationDao().getForBook(bookId).filter { it.chapterIndex != null && it.id !in cgIds && existing.none { use -> use.illustrationId == it.id } }.forEach {
            database.workbenchRefinementDao().saveUse(IllustrationUseEntity(bookId, "inline:${it.id}", it.id, it.chapterIndex,
                it.charOffset ?: 0, it.textAnchorJson, "INLINE", "", true, it.createdAt))
        }
        reconcileStageUses(bookId)
    }

    private suspend fun reconcileStageUses(bookId: Long) {
        val assets = database.novelStageDao().getAssets(bookId)
        val people = dao.characters(bookId)
        val existing = database.workbenchRefinementDao().uses(bookId)
        for (row in database.novelStageDao().observeMarks(bookId).first().filter { it.status == "DONE" }) {
            val marks = NovelMarksCodec.decode(row.marksJson) ?: continue
            for (asset in assets) {
                val used = when {
                    asset.kind == "BACKGROUND" -> marks.places.any { it.place == asset.name }
                    asset.kind.startsWith("SPRITE") -> people.firstOrNull { it.characterKey == asset.name }?.let { person ->
                        val names = workbenchNames(person.name, person.aliases)
                        marks.lines.values.flatten().any { quote ->
                            quote != null && (quote.who.lowercase() in names || NovelCastMarks.canonicalName(marks, quote.who).lowercase() in names)
                        }
                    } == true
                    else -> false
                }
                val key = "${asset.kind}:${asset.name}:chapter:${row.chapterIndex}"
                if (!used) {
                    database.workbenchRefinementDao().retireUse(bookId, key)
                    continue
                }
                if (database.illustrationDao().get(asset.illustrationId) == null) continue
                if (existing.any { it.useKey == key && it.illustrationId == asset.illustrationId && it.current }) continue
                database.workbenchRefinementDao().retireUse(bookId, key)
                database.workbenchRefinementDao().saveUse(IllustrationUseEntity(bookId, key, asset.illustrationId,
                    row.chapterIndex, 0, "", asset.kind, asset.name.takeIf { asset.kind.startsWith("SPRITE") }.orEmpty(), true, now()))
            }
        }
    }

    suspend fun planChapters(bookId: Long, start: Int, end: Int, readBounded: Boolean, prepareArt: Boolean = false, force: Boolean = false): Int =
        planChapterBatch(bookId, start, end, readBounded, prepareArt, force).let { it.queued + it.upgraded }

    suspend fun planChapterBatch(bookId: Long, start: Int, end: Int, readBounded: Boolean,
        prepareArt: Boolean = false, force: Boolean = false): ChapterPlanResult = edits.withLock {
        planChapterTasks(database, library, bookId, start, end, readBounded, prepareArt, force,
            text(R.string.wb_book_missing), text(R.string.wb_range_invalid))
    }

    suspend fun renameImage(bookId: Long, imageId: Long, name: String) = edits.withLock {
        val clean = name.trim()
        require(clean.isNotEmpty() && clean.length <= 80 && clean.none { it == '\n' || it == '\r' }) { text(R.string.wb_name_invalid) }
        val image = database.illustrationDao().get(imageId) ?: error(text(R.string.wb_candidate_missing))
        require(image.bookId == bookId) { text(R.string.wb_candidate_missing) }
        database.illustrationDao().rename(imageId, bookId, clean)
    }

    suspend fun chapterParagraphs(bookId: Long, chapterIndex: Int): List<NovelChapterParagraph> = withContext(Dispatchers.IO) {
        val chapter = library.getChapters(bookId).firstOrNull { it.chapterIndex == chapterIndex } ?: return@withContext emptyList()
        NovelChapterText.paragraphs(library.readChapterText(bookId, chapter), chapter.title)
    }

    suspend fun saveChapterCandidate(expected: NovelWorkbenchTaskEntity, result: NovelMarkResult) = edits.withLock {
        require(expected.kind == "MARK" && expected.status == "REVIEW" && dao.task(expected.id) == expected &&
            library.bookTextRevision(expected.bookId) == expected.sourceRevision) { text(R.string.wb_result_changed) }
        require(validChapterResultEdit(NovelMarksCodec.decode(expected.candidateJson), result)) { text(R.string.wb_result_invalid) }
        dao.saveTask(expected.copy(candidateJson = NovelMarksCodec.encode(result), updatedAt = maxOf(now(), expected.updatedAt + 1)))
    }

    /** Optimistic edit: never overwrite a newer adopted result or a changed text revision. */
    suspend fun saveChapterResult(expected: ChapterStageMarkEntity, result: NovelMarkResult) = edits.withLock {
        database.withTransaction {
            val current = database.novelStageDao().getMark(expected.bookId, expected.chapterIndex)
            require(current == expected && current.status == "DONE" &&
                library.bookTextRevision(expected.bookId) == expected.sourceRevision) { text(R.string.wb_result_changed) }
            require(validChapterResultEdit(NovelMarksCodec.decode(expected.marksJson), result)) { text(R.string.wb_result_invalid) }
            database.novelStageDao().saveMark(expected.copy(marksJson = NovelMarksCodec.encode(result), updatedAt = maxOf(now(), expected.updatedAt + 1)))
            mergeCharacters(expected.bookId, expected.chapterIndex, result)
            reconcileStageUses(expected.bookId)
        }
    }

    /** Import existing cast incrementally; no role pruning or positional matching. */
    suspend fun importCharacters(bookId: Long) = edits.withLock {
        val marks = database.novelStageDao().observeMarks(bookId).first()
        val revision = library.bookTextRevision(bookId)
        marks.filter { it.status == "DONE" && it.sourceRevision == revision }.forEach { row ->
            NovelMarksCodec.decode(row.marksJson)?.let { mergeCharacters(bookId, row.chapterIndex, it) }
        }
    }

    private suspend fun mergeCharacters(bookId: Long, chapter: Int, marks: NovelMarkResult) {
        val people = dao.characters(bookId).toMutableList()
        for (person in marks.cast) {
            val found = matchWorkbenchCharacter(people, person.name, person.aliases)
            val appearance = listOf(person.looks, person.outfit).filter(String::isNotBlank).joinToString(", ")
            val updated = found?.copy(
                description = found.description.ifBlank { person.about },
                appearance = if (found.appearanceLocked) found.appearance else found.appearance.ifBlank { appearance },
                updatedAt = now()
            ) ?: NovelWorkbenchCharacterEntity(bookId, person.name, person.name, person.aliases, person.about,
                appearance, chapter, updatedAt = now())
            // An alias collision cannot replace the existing character's immutable key.
            if (found == null && people.any { it.characterKey == updated.characterKey }) continue
            dao.saveCharacter(updated)
            people.removeAll { it.characterKey == updated.characterKey }
            people += updated
        }
    }

    suspend fun confirmCharacter(proposal: NovelWorkbenchCharacterEntity) = edits.withLock {
        val current = dao.characters(proposal.bookId).firstOrNull { it.characterKey == proposal.characterKey }
            ?: error(text(R.string.wb_character_missing))
        val name = proposal.name.trim()
        require(name.isNotEmpty() && name.length <= 80 && proposal.appearance.length <= 12_000) { text(R.string.wb_character_invalid) }
        val roles = audiobook.getRoles(proposal.bookId)
        val bound = current.roleId?.let { id -> roles.firstOrNull { it.id == id } }
        val oldNames = workbenchNames(current.name, current.aliases)
        val matches = roles.filter { it.kind == "CHARACTER" && workbenchNames(it.name, it.aliases).intersect(oldNames).isNotEmpty() }
        require(bound != null || matches.size <= 1) { text(R.string.wb_alias_ambiguous) }
        val selected = bound ?: matches.singleOrNull()
        val aliases = (workbenchNames(proposal.aliases, current.name) + current.characterKey).filter { it != name.lowercase() }.joinToString(",")
        val oldLook = consistency.looks(proposal.bookId).firstOrNull {
            it.characterKey == current.characterKey && it.sinceChapter == current.sinceChapter
        }
        val engine = ttsSettings.current().engineMode.name
        database.withTransaction {
            val role = if (selected != null) {
                if (selected.name != name || selected.aliases != aliases) audiobook.updateRole(selected.copy(name = name, aliases = aliases))
                selected
            } else audiobook.addRole(AudiobookRoleEntity(bookId = proposal.bookId, name = name, aliases = aliases,
                kind = "CHARACTER", engine = engine, sortOrder = roles.size, color = "#5C6BC0"))
            val accepted = proposal.copy(name = name, aliases = aliases, confirmed = true, roleId = role.id, updatedAt = now())
            dao.saveCharacter(accepted)
            consistency.saveLook(proposal.bookId, (oldLook ?: LookSpec(current.characterKey, current.characterKey, name,
                sinceChapter = current.sinceChapter)).copy(name = name, natural = accepted.appearance,
                tags = accepted.appearance.takeIf { raw -> raw.none { it in '\u3400'..'\u9FFF' } }.orEmpty(), source = "manual"))
        }
    }

    suspend fun planArt(bookId: Long, start: Int, end: Int, onlyCharacter: String? = null): Int {
        val planned = proposeArt(bookId, start, end, onlyCharacter)
        edits.withLock { planned.forEach { dao.saveTask(it) } }
        return planned.size
    }

    suspend fun proposeAdoptedArt(bookId: Long, chapters: List<Int>, readBounded: Boolean): List<NovelWorkbenchTaskEntity> {
        val book = library.getBook(bookId)?.takeIf { it.removedAt == 0L } ?: error(text(R.string.wb_book_missing))
        val scope = if (readBounded) ReadingScope.uptoProgress(book) else ReadingScope.WholeBook
        return chapters.flatMap { proposeArt(bookId, it, it, authorizedScope = scope) }
            .distinctBy { it.kind to it.assetKey }
    }

    suspend fun proposeArt(bookId: Long, start: Int, end: Int, onlyCharacter: String? = null, force: Boolean = false,
        authorizedScope: ReadingScope = ReadingScope.WholeBook) = edits.withLock {
        val revision = library.bookTextRevision(bookId)
        val people = dao.characters(bookId)
        val existing = dao.tasks(bookId)
        val uses = database.workbenchRefinementDao().uses(bookId)
        val assets = database.novelStageDao().getAssets(bookId).filter { asset ->
            database.illustrationDao().get(asset.illustrationId) != null && uses.filter { it.useKey == "${asset.kind}:${asset.name}" }.let { rows -> rows.isEmpty() || rows.any { it.current } }
        }
        val proposed = mutableListOf<NovelWorkbenchTaskEntity>()
        val batchId = UUID.randomUUID().toString()
        // Cast entries have chapter-level provenance. Only include a new boundary-chapter
        // character when that chapter is wholly authorized; a partial mark has no cast offsets.
        val boundaryComplete = authorizedScope.maxCharOffset == Int.MAX_VALUE ||
            library.getChapters(bookId).firstOrNull { it.chapterIndex == authorizedScope.maxChapterIndex }?.let {
                library.readChapterText(bookId, it).length <= authorizedScope.maxCharOffset
            } == true
        suspend fun add(kind: String, key: String, label: String, chapter: Int, prompt: String,
            source: String = "", offset: Int = 0, limit: Int = Int.MAX_VALUE) {
            if (prompt.isBlank()) return
            if (proposed.any { it.kind == kind && it.assetKey == key }) return
            if (!force && assets.any { it.kind == kind && it.name == key }) return
            if (!force && existing.any { it.kind == kind && it.assetKey == key && it.sourceRevision == revision && it.status in ACTIVE_OR_RESULT && it.status != "DONE" }) return
            val stamp = now()
            proposed += NovelWorkbenchTaskEntity(UUID.randomUUID().toString(), bookId, chapter, kind, key, label,
                prompt, source, offset, limit, revision, createdAt = stamp, updatedAt = stamp, batchId = batchId)
        }
        database.withTransaction {
            for (person in people.filter { it.confirmed && it.appearance.isNotBlank() && it.sinceChapter <= end &&
                authorizedScope.allowsChapter(it.sinceChapter) && (it.sinceChapter < authorizedScope.maxChapterIndex || boundaryComplete) &&
                (onlyCharacter == null || it.characterKey == onlyCharacter) }) {
                add("SPRITE", person.characterKey, person.name, person.sinceChapter,
                    "single character, full body, standing, centered, plain white background, clean silhouette, ${person.appearance}")
            }
            if (onlyCharacter == null) {
                for (chapter in library.getChapters(bookId).filter { it.chapterIndex in start..end && authorizedScope.allowsChapter(it.chapterIndex) }) {
                    val row = database.novelStageDao().getMark(bookId, chapter.chapterIndex)
                        ?.takeIf { it.status == "DONE" && it.sourceRevision == revision } ?: continue
                    val marks = NovelMarksCodec.decode(row.marksJson) ?: continue
                    val body = library.readChapterText(bookId, chapter)
                    val limit = minOf(row.scopeEnd, authorizedScope.readableEnd(chapter.chapterIndex, body))
                    val paragraphs = NovelChapterText.paragraphs(body, chapter.title)
                    fun readable(paragraphNo: Int) = paragraphs.getOrNull(paragraphNo - 1)?.end?.let { it <= limit } == true
                    for (place in marks.places.filter { readable(it.paragraphNo) }.distinctBy { it.place }) {
                        add("BACKGROUND", place.place, place.place, chapter.chapterIndex,
                            "wide establishing background, no people, ${place.place}, ${place.time}", limit = limit)
                    }
                    marks.cg?.takeIf { readable(it.paragraphNo) && (force || row.cgIllustrationId == null || database.illustrationDao().get(row.cgIllustrationId) == null) }?.let { cg ->
                        val paragraph = paragraphs.getOrNull(cg.paragraphNo - 1)
                        if (paragraph != null) add("CG", chapter.chapterIndex.toString(), chapter.title, chapter.chapterIndex,
                            cg.description, paragraph.text, paragraph.start, limit)
                    }
                }
            }
        }
        proposed
    }

    suspend fun pause(bookId: Long) = edits.withLock {
        database.workbenchRefinementDao().saveExecution(WorkbenchExecutionEntity(bookId, true))
        dao.changeStatus(bookId, "PENDING", "PAUSED", now())
    }
    suspend fun resume(bookId: Long) {
        database.workbenchRefinementDao().saveExecution(WorkbenchExecutionEntity(bookId, false))
        dao.changeStatus(bookId, "PAUSED", "PENDING", now())
        NovelWorkbenchWorker.enqueue(context, bookId)
    }

    suspend fun isPaused(bookId: Long): Boolean =
        database.workbenchRefinementDao().paused(bookId) == true
    suspend fun retry(bookId: Long, taskId: String? = null) = edits.withLock {
        val paused = database.workbenchRefinementDao().paused(bookId) == true
        for (task in dao.tasks(bookId).filter { it.canRetry(taskId) }) {
            dao.saveTask(task.copy(status = if (paused) "PAUSED" else "PENDING", error = "", updatedAt = now()))
        }
        if (!paused) NovelWorkbenchWorker.enqueue(context, bookId)
    }

    /** A killed in-flight request is UNKNOWN, never automatically billed a second time. */
    suspend fun run(bookId: Long, onProgress: suspend (WorkbenchCounts) -> Unit = {}) {
        if (!activeGuard.withLock { activeBooks.add(bookId) }) return
        try {
            dao.changeStatus(bookId, "RUNNING", "UNKNOWN", now())
            while (currentCoroutineContext().isActive) {
                if (database.workbenchRefinementDao().paused(bookId) == true) break
                val pending = dao.tasks(bookId).filter { it.status == "PENDING" }
                if (pending.isEmpty()) break
                val mark = pending.firstOrNull { it.kind == "MARK" }
                if (mark != null) execute(mark, null) else {
                    val dispatch = imageSettings.currentGenerationDispatchSettings()
                    val lanesByRequirements = mutableMapOf<ImageGenerationChannelRequirements, List<ImageGenerationChannel>>()
                    val rotation = ImageChannelRotation()
                    val jobs = pending.map { task ->
                        val snapshot = GenerationRequestSnapshot.decode(task.requestSnapshotJson)
                        if (snapshot != null) {
                            task to WorkbenchLaneRoute(snapshot.recipe.automaticRouting,
                                channels.resolveSnapshot(snapshot, snapshot.channelSlot))
                        } else if (task.requestSnapshotJson.isNotBlank()) {
                            // A present but unreadable frozen request cannot safely fall back to
                            // the current channel pool; block it so a changed request is never sent.
                            dao.saveTask(task.copy(status = "BLOCKED", error = text(R.string.wb_config_changed), updatedAt = now()))
                            task to WorkbenchLaneRoute(false, null)
                        } else {
                            val stored = ImageRecipeCodec.decode(task.recipeJson)
                            val purpose = ImagePurpose.fromTask(task.kind)
                            // Rows from before automaticRouting was persisted have no frozen route
                            // intent. When dispatch is enabled, recover them into the current pool;
                            // explicit false remains a deliberate fixed-channel request.
                            val automatic = dispatch.enabled && (stored == null ||
                                !ImageRecipeCodec.hasAutomaticRoutingField(task.recipeJson) || stored.automaticRouting)
                            val requirements = (stored?.generationChannelRequirements()
                                ?: ImageGenerationChannelRequirements()).copy(
                                backend = if (automatic) "" else stored?.backend.orEmpty(),
                                preferredPresetId = stored?.generationChannelPresetId,
                                purpose = purpose,
                                nsfw = stored?.nsfw ?: false,
                                automatic = automatic
                            )
                            val lanes = lanesByRequirements[requirements] ?: channels.resolve(dispatch, requirements)
                                .also { lanesByRequirements[requirements] = it }
                            task to WorkbenchLaneRoute(automatic, lanes.takeIf { it.isNotEmpty() }?.let(rotation::next))
                        }
                    }
                    com.mozhi.reader.feature.illustration.dispatchGenerationSlots(jobs,
                        if (dispatch.enabled) dispatch.maxConcurrency else 1,
                        laneKey = { (_, route) -> route.channel?.resolved?.let(ImageGenerationLanes::identity) }) { (task, route) ->
                        execute(task, route.channel, route.automaticRouting)
                    }
                }
                onProgress(WorkbenchCounts.of(dao.tasks(bookId)))
            }
        } finally { activeGuard.withLock { activeBooks.remove(bookId) } }
    }

    private suspend fun execute(queuedTask: NovelWorkbenchTaskEntity, channel: ImageGenerationChannel?, automaticRouting: Boolean? = null) {
        val task = edits.withLock {
            if (database.workbenchRefinementDao().paused(queuedTask.bookId) == true || dao.claim(queuedTask.id, now()) == 0) return
            dao.task(queuedTask.id) ?: return
        }
        var snapshot = task
        var imageRequestStarted = false
        try {
            val book = library.getBook(task.bookId)?.takeIf { it.removedAt == 0L } ?: error(text(R.string.wb_book_missing))
            require(library.bookTextRevision(book.id) == task.sourceRevision) { text(R.string.wb_source_changed) }
            if (task.kind == "MARK") {
                val outcome = director.analyzeChapter(task.bookId, task.chapterIndex, task.scopeEnd)
                val marks = (outcome as? NovelMarkOutcome.Success)?.marks
                    ?: error((outcome as? NovelMarkOutcome.Failed)?.message ?: text(R.string.wb_mark_failed))
                withContext(NonCancellable) {
                    edits.withLock {
                        database.withTransaction {
                            require(library.bookTextRevision(book.id) == task.sourceRevision) { text(R.string.wb_source_changed) }
                            val latest = dao.task(task.id) ?: return@withTransaction
                            dao.saveTask(latest.copy(status = "REVIEW", candidateJson = NovelMarksCodec.encode(marks), updatedAt = now()))
                        }
                    }
                }
            } else {
                val requestSnapshot = GenerationRequestSnapshot.decode(task.requestSnapshotJson)
                val stored = requestSnapshot?.channels?.let { it.getOrNull(requestSnapshot.channelSlot % it.size.coerceAtLeast(1)) }?.recipe
                    ?: ImageRecipeCodec.decode(task.recipeJson)
                val selected = if (requestSnapshot != null) {
                    channels.resolveSnapshot(requestSnapshot, requestSnapshot.channelSlot)
                        ?: throw WorkbenchConfigurationChanged()
                } else channel ?: error(text(R.string.wb_channel_missing))
                if (requestSnapshot != null && requestSnapshot.referenceVersions.isNotEmpty() &&
                    runCatching { consistency.referenceVersions(requestSnapshot.recipe) }.getOrNull() != requestSnapshot.referenceVersions) throw WorkbenchConfigurationChanged()
                val purpose = ImagePurpose.fromTask(task.kind)
                val useAutomaticRouting = automaticRouting ?: stored?.automaticRouting ?: false
                val look = dao.characters(task.bookId).firstOrNull { it.characterKey == task.assetKey && it.confirmed }
                val recipe = stored?.copy(
                    backend = if (useAutomaticRouting) selected.resolved.label else stored.backend,
                    generationChannelPresetId = if (useAutomaticRouting) selected.presetId
                        else stored.generationChannelPresetId ?: selected.presetId,
                    purpose = purpose,
                    automaticRouting = useAutomaticRouting
                ) ?: ImageRecipe(style = consistency.style(task.bookId),
                    cast = if (task.kind == "SPRITE" && look != null) listOf(consistency.translateLook(
                        LookSpec(look.characterKey, look.characterKey, look.name, look.sinceChapter, look.appearance))) else emptyList(),
                    shot = ShotSpec(action = task.prompt), seed = kotlin.random.Random.nextLong(0x1_0000_0000L),
                    size = if (task.kind == "SPRITE") "832x1216" else "1216x832",
                    backend = selected.resolved.label, generationChannelPresetId = selected.presetId,
                    purpose = purpose, automaticRouting = useAutomaticRouting)
                val decision = media.authorizeImageRequest(recipe.size, automation = requestSnapshot == null,
                    allowPaidRequest = requestSnapshot?.billingConfirmed == true, resolved = selected.resolved)
                snapshot = snapshot.copy(recipeJson = recipe.copy(size = decision.effectiveSize).encode(), channelName = selected.name)
                dao.saveTask(snapshot.copy(updatedAt = now()))
                imageRequestStarted = true
                val generated = media.generateIllustration(task.bookId,
                    task.chapterIndex.takeIf { task.kind in setOf("CG", "INLINE") }, task.charOffset.takeIf { task.kind in setOf("CG", "INLINE") },
                    task.sourceText, task.prompt, null, persist = false, recipe = recipe.copy(size = decision.effectiveSize),
                    resolvedClient = selected.resolved, authorizedScope = ReadingScope.upto(task.chapterIndex, task.scopeEnd),
                    automation = requestSnapshot == null, allowPaidRequest = requestSnapshot?.billingConfirmed == true,
                    beforePaidRequest = { library.getBook(book.id)?.removedAt == 0L && library.bookTextRevision(book.id) == task.sourceRevision })
                withContext(NonCancellable) {
                    dao.saveTask(snapshot.copy(status = "REVIEW", candidateJson = WorkbenchCandidate.from(generated).encode(), updatedAt = now()))
                }
            }
        } catch (_: WorkbenchConfigurationChanged) {
            saveExecutionFailure(snapshot, "BLOCKED", text(R.string.wb_config_changed))
        } catch (cancelled: CancellationException) {
            saveExecutionFailure(snapshot, "UNKNOWN", text(R.string.wb_unknown_hint))
            throw cancelled
        } catch (error: Exception) {
            val unknown = imageRequestStarted && isWorkbenchRequestOutcomeUnknown(error)
            saveExecutionFailure(snapshot, if (unknown) "UNKNOWN" else "FAILED",
                if (unknown) text(R.string.wb_unknown_hint) else error.message.orEmpty().take(500))
        }
    }

    private suspend fun saveExecutionFailure(snapshot: NovelWorkbenchTaskEntity, status: String, error: String) =
        withContext(NonCancellable) {
            edits.withLock {
                val latest = dao.task(snapshot.id) ?: return@withLock
                val result = if (snapshot.kind == "MARK") latest else snapshot
                dao.saveTask(result.copy(status = status, error = error, updatedAt = now()))
            }
        }

    suspend fun adopt(taskId: String): NovelWorkbenchTaskEntity? = edits.withLock {
        adoptWorkbenchTask(database, library, illustrations, consistency, taskId,
            mergeCharacters = ::mergeCharacters, reconcileStageUses = ::reconcileStageUses, text = ::text)
    }

    suspend fun adoptReviewedChapter(review: ChapterReviewDecision): NovelWorkbenchTaskEntity? = edits.withLock {
        adoptWorkbenchTask(database, library, illustrations, consistency, review.expected.id, review,
            ::mergeCharacters, ::reconcileStageUses, ::text)
    }

    suspend fun discard(taskId: String) = edits.withLock {
        val task = dao.task(taskId)?.takeIf { it.status == "REVIEW" } ?: return@withLock
        dao.saveTask(task.copy(status = "DISMISSED", updatedAt = now()))
        if (task.kind != "MARK") WorkbenchCandidate.decode(task.candidateJson)?.let {
            illustrations.discardStudioCandidate(task.bookId, it.imagePath)
        }
    }

    companion object {
        private val ACTIVE_OR_RESULT = setOf("PENDING", "PAUSED", "RUNNING", "REVIEW", "DONE", "UNKNOWN")
    }
}

private class WorkbenchConfigurationChanged : IllegalStateException()
