package com.mozhi.reader.ai.novel

import android.content.Context
import androidx.room.withTransaction
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.core.library.*
import com.mozhi.reader.core.media.ImageApiSettingsStore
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
    private fun now() = System.currentTimeMillis()
    private fun text(id: Int) = context.getString(id)

    suspend fun drafts(tasks: List<NovelWorkbenchTaskEntity>): List<GenerationPlanItem> = tasks.map { task ->
        val preferenceDao = database.workbenchRefinementDao()
        var bookDefault = preferenceDao.preference(task.bookId, "BOOK")
        if (bookDefault == null) {
            val config = imageSettings.current()
            val draft = GenerationDraft("", "", config.negativePrompt, config.activePresetId, size = config.effectiveSize, aspectRatio = config.aspectRatio, resolution = config.resolution, assetOrientedSize = true)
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
            }))
    }

    suspend fun generationChannel(presetId: String?) = channels.resolveOne(presetId)

    suspend fun saveDefault(bookId: Long, type: String, draft: GenerationDraft) {
        database.workbenchRefinementDao().savePreference(GenerationPreferenceEntity(bookId, type,
            ImageRecipeCodec.json.encodeToString(GenerationDraft.serializer(), draft.copy(taskId = "", positive = "", count = 1, original = null, assetOrientedSize = false))))
    }

    suspend fun submit(items: List<GenerationPlanItem>, billingConfirmed: Boolean) = edits.withLock {
        val submissions = mutableListOf<NovelWorkbenchTaskEntity>()
        val batch = UUID.randomUUID().toString()
        for ((task, draft) in items.filterNot { it.draft.skipped }) {
            if (dao.task(task.id) != null) continue // duplicate tap cannot submit a second time
            require(draft.positive.isNotBlank() && draft.positive.length <= 12_000 && draft.negative.length <= 12_000)
            require(library.bookTextRevision(task.bookId) == task.sourceRevision) { text(R.string.wb_source_changed) }
            val selected = channels.resolveOne(draft.presetId) ?: error(text(R.string.wb_channel_missing))
            val allowed = if (draft.allowedPresetIds.isEmpty()) listOf(selected) else draft.allowedPresetIds.map { id ->
                channels.resolveOne(id) ?: error(text(R.string.wb_channel_missing))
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
                    generationChannelPresetId = selected.presetId, exactRequest = true,
                    generation = RecipeGenerationParameters(decision.effectiveSteps, cfg.sampler, cfg.scale,
                        cfg.aspectRatio.takeIf(String::isNotBlank), cfg.resolution.takeIf(String::isNotBlank)),
                    referenceVersions = historical?.takeIf { it.references.isNotEmpty() }?.let { consistency.referenceVersions(it) }.orEmpty())
                require(allowed.all { lane -> lane.resolved.client.capabilities.let {
                    it.maxReferences >= recipe.references.size &&
                        it.maxCharacterReferences >= recipe.references.count { ref -> ref.kind == ReferenceKind.CHARACTER } &&
                        (it.multilingual || (draft.positive + draft.negative).none { char -> char in '\u3400'..'\u9FFF' }) &&
                        (recipe.seed == null || it.seed)
                } }) { text(R.string.wb_exact_model_required) }
                val request = GenerationRequestSnapshot(recipe,
                    allowed.map { GenerationChannelSnapshot(it.presetId, it.name, it.resolved.label, it.configurationHash()) },
                    decision.effectiveSteps, cfg.sampler, cfg.scale, cfg.aspectRatio, cfg.resolution, billingConfirmed,
                    referenceVersions = if (recipe.references.isEmpty()) emptyMap() else consistency.referenceVersions(recipe), channelSlot = submissions.size)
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
            image.prompt, image.prompt, image.sourceText, use?.charOffset ?: doneTask?.charOffset ?: image.charOffset ?: 0,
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
                        marks.lines.values.flatten().any { quote -> quote?.who?.lowercase() in names }
                    } == true
                    else -> false
                }
                if (!used || database.illustrationDao().get(asset.illustrationId) == null) continue
                val key = "${asset.kind}:${asset.name}:chapter:${row.chapterIndex}"
                if (existing.any { it.useKey == key && it.illustrationId == asset.illustrationId && it.current }) continue
                database.workbenchRefinementDao().retireUse(bookId, key)
                database.workbenchRefinementDao().saveUse(IllustrationUseEntity(bookId, key, asset.illustrationId,
                    row.chapterIndex, 0, "", asset.kind, asset.name.takeIf { asset.kind.startsWith("SPRITE") }.orEmpty(), true, now()))
            }
        }
    }

    suspend fun planChapters(bookId: Long, start: Int, end: Int, readBounded: Boolean, prepareArt: Boolean = false) = edits.withLock {
        val book = library.getBook(bookId)?.takeIf { it.removedAt == 0L } ?: error(text(R.string.wb_book_missing))
        val chapters = library.getChapters(bookId)
        require(start >= 0 && end >= start && end < chapters.size && end - start < 100) { text(R.string.wb_range_invalid) }
        val scope = if (readBounded) ReadingScope.uptoProgress(book) else ReadingScope.upto(end, Int.MAX_VALUE)
        val revision = library.bookTextRevision(bookId)
        val existing = dao.tasks(bookId)
        val batchId = UUID.randomUUID().toString()
        var added = 0
        database.withTransaction {
            for (chapter in chapters.filter { it.chapterIndex in start..end && scope.allowsChapter(it.chapterIndex) }) {
                val body = library.readChapterText(bookId, chapter)
                val limit = scope.readableEnd(chapter.chapterIndex, body)
                if (limit == 0) continue
                val saved = database.novelStageDao().getMark(bookId, chapter.chapterIndex)
                if (saved?.status == "DONE" && saved.sourceRevision == revision && saved.scopeEnd >= limit) continue
                if (existing.any { it.kind == "MARK" && it.chapterIndex == chapter.chapterIndex && it.sourceRevision == revision &&
                        it.scopeEnd >= limit && it.status in ACTIVE_OR_RESULT }) continue
                val stamp = now()
                dao.saveTask(NovelWorkbenchTaskEntity(UUID.randomUUID().toString(), bookId, chapter.chapterIndex,
                    "MARK", chapter.chapterIndex.toString(), chapter.title, prompt = if (prepareArt) "PREPARE_ART" else "", scopeEnd = limit,
                    sourceRevision = revision, status = if (database.workbenchRefinementDao().paused(bookId) == true) "PAUSED" else "PENDING", batchId = batchId, createdAt = stamp, updatedAt = stamp))
                added++
            }
        }
        added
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

    suspend fun proposeArt(bookId: Long, start: Int, end: Int, onlyCharacter: String? = null, force: Boolean = false) = edits.withLock {
        val revision = library.bookTextRevision(bookId)
        val people = dao.characters(bookId)
        val existing = dao.tasks(bookId)
        val uses = database.workbenchRefinementDao().uses(bookId)
        val assets = database.novelStageDao().getAssets(bookId).filter { asset ->
            database.illustrationDao().get(asset.illustrationId) != null && uses.filter { it.useKey == "${asset.kind}:${asset.name}" }.let { rows -> rows.isEmpty() || rows.any { it.current } }
        }
        val proposed = mutableListOf<NovelWorkbenchTaskEntity>()
        val batchId = UUID.randomUUID().toString()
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
                (onlyCharacter == null || it.characterKey == onlyCharacter) }) {
                add("SPRITE", person.characterKey, person.name, person.sinceChapter,
                    "single character, full body, standing, centered, plain white background, clean silhouette, ${person.appearance}")
            }
            if (onlyCharacter == null) {
                for (chapter in library.getChapters(bookId).filter { it.chapterIndex in start..end }) {
                    val row = database.novelStageDao().getMark(bookId, chapter.chapterIndex)
                        ?.takeIf { it.status == "DONE" && it.sourceRevision == revision } ?: continue
                    val marks = NovelMarksCodec.decode(row.marksJson) ?: continue
                    for (place in marks.places.distinctBy { it.place }) {
                        add("BACKGROUND", place.place, place.place, chapter.chapterIndex,
                            "wide establishing background, no people, ${place.place}, ${place.time}", limit = row.scopeEnd)
                    }
                    marks.cg?.takeIf { force || row.cgIllustrationId == null || database.illustrationDao().get(row.cgIllustrationId) == null }?.let { cg ->
                        val body = library.readChapterText(bookId, chapter).take(row.scopeEnd)
                        val paragraph = NovelChapterText.paragraphs(body, chapter.title).getOrNull(cg.paragraphNo - 1)
                        if (paragraph != null) add("CG", chapter.chapterIndex.toString(), chapter.title, chapter.chapterIndex,
                            cg.description, paragraph.text, paragraph.start, row.scopeEnd)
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
                    val lanes = if (pending.any { it.requestSnapshotJson.isBlank() }) channels.resolve(dispatch, ImageGenerationChannelRequirements()) else emptyList()
                    val selected = if (dispatch.enabled) lanes else lanes.take(1)
                    val batch = pending.take(if (dispatch.enabled) dispatch.maxConcurrency else 1)
                    supervisorScope {
                        batch.mapIndexed { index, task -> async {
                            execute(task, selected.getOrNull(if (selected.isEmpty()) 0 else index % selected.size))
                        } }.awaitAll()
                    }
                }
                onProgress(WorkbenchCounts.of(dao.tasks(bookId)))
            }
        } finally { activeGuard.withLock { activeBooks.remove(bookId) } }
    }

    private suspend fun execute(task: NovelWorkbenchTaskEntity, channel: ImageGenerationChannel?) {
        if (database.workbenchRefinementDao().paused(task.bookId) == true || dao.claim(task.id, now()) == 0) return
        var snapshot = task.copy(status = "RUNNING")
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
                            dao.saveTask(snapshot.copy(status = "REVIEW", candidateJson = NovelMarksCodec.encode(marks), updatedAt = now()))
                        }
                    }
                }
            } else {
                val stored = ImageRecipeCodec.decode(task.recipeJson)
                val requestSnapshot = GenerationRequestSnapshot.decode(task.requestSnapshotJson)
                val selected = if (requestSnapshot != null) {
                    channels.resolveSnapshot(requestSnapshot, requestSnapshot.channelSlot)
                        ?: throw WorkbenchConfigurationChanged()
                } else if (stored?.generationChannelPresetId != null) {
                    channels.resolveOne(stored.generationChannelPresetId, stored.generationChannelRequirements())
                        ?: error(text(R.string.wb_channel_missing))
                } else channel ?: error(text(R.string.wb_channel_missing))
                if (requestSnapshot != null && requestSnapshot.referenceVersions.isNotEmpty() &&
                    runCatching { consistency.referenceVersions(requestSnapshot.recipe) }.getOrNull() != requestSnapshot.referenceVersions) throw WorkbenchConfigurationChanged()
                val look = dao.characters(task.bookId).firstOrNull { it.characterKey == task.assetKey && it.confirmed }
                val recipe = stored ?: ImageRecipe(style = consistency.style(task.bookId),
                    cast = if (task.kind == "SPRITE" && look != null) listOf(consistency.translateLook(
                        LookSpec(look.characterKey, look.characterKey, look.name, look.sinceChapter, look.appearance))) else emptyList(),
                    shot = ShotSpec(action = task.prompt), seed = kotlin.random.Random.nextLong(0x1_0000_0000L),
                    size = if (task.kind == "SPRITE") "832x1216" else "1216x832",
                    backend = selected.resolved.label, generationChannelPresetId = selected.presetId)
                val decision = media.authorizeImageRequest(recipe.size, automation = requestSnapshot == null,
                    allowPaidRequest = requestSnapshot?.billingConfirmed == true, resolved = selected.resolved)
                snapshot = snapshot.copy(recipeJson = recipe.copy(size = decision.effectiveSize).encode(), channelName = selected.name)
                dao.saveTask(snapshot.copy(updatedAt = now()))
                imageRequestStarted = true
                val generated = media.generateIllustration(task.bookId,
                    task.chapterIndex.takeIf { task.kind in setOf("CG", "INLINE") }, task.charOffset.takeIf { task.kind in setOf("CG", "INLINE") },
                    task.sourceText, task.prompt, null, persist = false, recipe = recipe.copy(size = decision.effectiveSize),
                    resolvedClient = selected.resolved, authorizedScope = ReadingScope.upto(task.chapterIndex, task.scopeEnd),
                    beforePaidRequest = { library.getBook(book.id)?.removedAt == 0L && library.bookTextRevision(book.id) == task.sourceRevision })
                withContext(NonCancellable) {
                    dao.saveTask(snapshot.copy(status = "REVIEW", candidateJson = WorkbenchCandidate.from(generated).encode(), updatedAt = now()))
                }
            }
        } catch (_: WorkbenchConfigurationChanged) {
            dao.saveTask(snapshot.copy(status = "BLOCKED", error = text(R.string.wb_config_changed), updatedAt = now()))
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { dao.saveTask(snapshot.copy(status = "UNKNOWN", error = text(R.string.wb_unknown_hint), updatedAt = now())) }
            throw cancelled
        } catch (error: Exception) {
            val unknown = imageRequestStarted && isWorkbenchRequestOutcomeUnknown(error)
            dao.saveTask(snapshot.copy(status = if (unknown) "UNKNOWN" else "FAILED",
                error = if (unknown) text(R.string.wb_unknown_hint) else error.message.orEmpty().take(500), updatedAt = now()))
        }
    }

    suspend fun adopt(taskId: String) = edits.withLock {
        val task = dao.task(taskId)?.takeIf { it.status == "REVIEW" } ?: return@withLock
        require(library.bookTextRevision(task.bookId) == task.sourceRevision) { text(R.string.wb_source_changed) }
        if (task.kind == "MARK") {
            val marks = NovelMarksCodec.decode(task.candidateJson) ?: error(text(R.string.wb_candidate_missing))
            withContext(NonCancellable) {
                database.withTransaction {
                    require(library.bookTextRevision(task.bookId) == task.sourceRevision) { text(R.string.wb_source_changed) }
                    val previous = database.novelStageDao().getMark(task.bookId, task.chapterIndex)
                        ?.takeIf { it.sourceRevision == task.sourceRevision }
                    database.novelStageDao().saveMark(ChapterStageMarkEntity(task.bookId, task.chapterIndex,
                        task.sourceRevision, "DONE", marksJson = NovelMarksCodec.encode(marks),
                        cgIllustrationId = previous?.cgIllustrationId, updatedAt = now(), scopeEnd = task.scopeEnd))
                    mergeCharacters(task.bookId, task.chapterIndex, marks)
                    reconcileStageUses(task.bookId)
                    dao.saveTask(task.copy(status = "DONE", updatedAt = now()))
                }
            }
        } else {
            val candidate = WorkbenchCandidate.decode(task.candidateJson)?.entity() ?: error(text(R.string.wb_candidate_missing))
            withContext(NonCancellable) {
                database.withTransaction {
                    val saved = illustrations.keepStudioCandidate(candidate, discardSourceAfterSave = false)
                    if (task.kind == "CG") {
                        val mark = database.novelStageDao().getMark(task.bookId, task.chapterIndex) ?: error(text(R.string.wb_mark_failed))
                        database.novelStageDao().saveMark(mark.copy(cgIllustrationId = saved.id, updatedAt = now()))
                    } else if (task.kind != "INLINE") database.novelStageDao().saveAsset(StageArtAssetEntity(task.bookId, task.kind, task.assetKey, saved.id, task.prompt, now()))
                    val sourceImage = task.sourceTaskId.removePrefix("image:").toLongOrNull()
                    val previousUses = sourceImage?.let { id -> database.workbenchRefinementDao().uses(task.bookId)
                        .filter { it.illustrationId == id && it.current } }.orEmpty()
                    if (previousUses.isNotEmpty()) {
                        // Replacing a shared asset updates each explicit use; the old file and relation remain history.
                        for (use in previousUses) {
                            database.workbenchRefinementDao().retireUse(task.bookId, use.useKey)
                            database.workbenchRefinementDao().saveUse(use.copy(illustrationId = saved.id, updatedAt = now()))
                            if (use.purpose == "CG" && use.chapterIndex != null) {
                                database.novelStageDao().getMark(task.bookId, use.chapterIndex)?.let { mark ->
                                    if (mark.cgIllustrationId == sourceImage) database.novelStageDao().saveMark(mark.copy(cgIllustrationId = saved.id, updatedAt = now()))
                                }
                            }
                        }
                    } else {
                        val useKey = if (task.kind == "CG") "CG:${task.chapterIndex}" else "${task.kind}:${task.assetKey}"
                        database.workbenchRefinementDao().retireUse(task.bookId, useKey)
                        database.workbenchRefinementDao().saveUse(IllustrationUseEntity(task.bookId, useKey, saved.id,
                            task.chapterIndex.takeUnless { task.kind.startsWith("SPRITE") }, task.charOffset,
                            saved.textAnchorJson, task.kind, task.assetKey.takeIf { task.kind.startsWith("SPRITE") }.orEmpty(), true, now()))
                    }
                    dao.saveTask(task.copy(status = "DONE", illustrationId = saved.id, updatedAt = now()))
                    reconcileStageUses(task.bookId)
                }
                illustrations.discardStudioCandidate(task.bookId, candidate.imagePath)
            }
        }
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
