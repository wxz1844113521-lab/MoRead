package com.mozhi.reader.feature.characters

import android.content.Context
import android.graphics.BitmapFactory
import com.mozhi.reader.ai.client.ImageRequest
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.ai.illustrationv2.BuiltinShotCompiler
import com.mozhi.reader.ai.media.AnchorPortraitFraming
import com.mozhi.reader.ai.media.CharacterAnchorPortraitPrompts
import com.mozhi.reader.ai.media.CharacterAnchorStore
import com.mozhi.reader.ai.media.CompiledAnchorPortraitPrompt
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageGenerationLanes
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.RecipeGenerationParameters
import com.mozhi.reader.core.illustration.vision.CharacterCardMeta
import com.mozhi.reader.core.illustrationv2.host.BuiltinCharacterDnaSupport
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.illustrationv2.host.stylePresetGenerationParameters
import com.mozhi.reader.core.media.ImageStorageQuality
import com.mozhi.reader.core.media.ImageStorageTranscoder
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext

/** Three-state description of how the active image channel will consume a generated anchor image. */
enum class AnchorChannelCapability {
    /** Native character reference / face-lock supported (e.g. NovelAI V4.5 / V5 official). */
    NATIVE_FACE_LOCK,
    /** Falls back to Vibe Transfer reference when no explicit character/style ref is set. */
    VIBE_FALLBACK,
    /** Relay or text-only backend: stored image serves as card avatar and display portrait only. */
    AVATAR_ONLY
}

/** Evaluated channel capability for the current book and active image-generation backend. */
data class AnchorCapabilityAssessment(
    val capability: AnchorChannelCapability,
    val channelLabel: String = "",
    val hasStyleReference: Boolean = false,
    val styleRefWillYield: Boolean = false
) {
    companion object {
        fun evaluate(
            capabilities: ImageCapabilities,
            channelLabel: String = "",
            hasStyleReference: Boolean = false
        ): AnchorCapabilityAssessment = when {
            capabilities.maxCharacterReferences > 0 && capabilities.maxReferences > 0 ->
                AnchorCapabilityAssessment(
                    capability = AnchorChannelCapability.NATIVE_FACE_LOCK,
                    channelLabel = channelLabel.trim(),
                    hasStyleReference = hasStyleReference,
                    styleRefWillYield = hasStyleReference && capabilities.exclusiveCharacterAndStyle
                )
            capabilities.vibe ->
                AnchorCapabilityAssessment(AnchorChannelCapability.VIBE_FALLBACK, channelLabel.trim(), hasStyleReference)
            else ->
                AnchorCapabilityAssessment(AnchorChannelCapability.AVATAR_ONLY, channelLabel.trim(), hasStyleReference)
        }
    }
}

/** Temporary portrait candidate stored strictly inside `cacheDir/anchor-candidates/<sessionId>/`. */
data class AnchorCandidate(
    val id: String,
    val index: Int,
    val filePath: String,
    val width: Int,
    val height: Int,
    val sizeLabel: String
)

enum class AnchorGenerationPhase { IDLE, PREPARING, GENERATING, READY, SAVING, ERROR }

data class AnchorGenerationUiState(
    val visible: Boolean = false,
    val characterKey: String = "",
    val characterName: String = "",
    val gender: String = CharacterCardMeta.GENDER_UNSPECIFIED,
    val permanentAppearance: String = "",
    val defaultOutfit: String = "",
    val hasExistingAnchor: Boolean = false,
    val framing: AnchorPortraitFraming = AnchorPortraitFraming.BUST_FACE_LOCK,
    val capability: AnchorCapabilityAssessment = AnchorCapabilityAssessment(AnchorChannelCapability.AVATAR_ONLY),
    val phase: AnchorGenerationPhase = AnchorGenerationPhase.IDLE,
    val sessionId: String? = null,
    val progressCompleted: Int = 0,
    val progressTotal: Int = CharacterAnchorGenerationStorage.CANDIDATE_COUNT,
    val candidates: List<AnchorCandidate> = emptyList(),
    val selectedCandidateId: String? = null,
    val compiledSize: String = CharacterAnchorPortraitPrompts.DEFAULT_SIZE,
    val usedSerialMode: Boolean = false,
    val usedChineseFallback: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Pure filesystem helpers for temporary anchor candidate isolation and atomic formal anchor writes.
 * Kept free of Android/Hilt dependencies so JVM tests verify cleanup and commit invariants directly.
 */
object CharacterAnchorGenerationStorage {
    const val CANDIDATE_COUNT = 2
    const val CACHE_SUBDIR = "anchor-candidates"
    const val ANCHORS_SUBDIR = "illustrations/anchors"
    const val SOURCE_LABEL_ONE_TAP = "one-tap-portrait"
    private val UNSAFE_KEY_CHARS = Regex("[^A-Za-z0-9_-]+")

    fun safeCharacterKey(rawKey: String): String {
        val cleaned = rawKey.trim().replace(UNSAFE_KEY_CHARS, "_").trim('_').take(80)
        return if (cleaned.isNotEmpty() && cleaned != "." && cleaned != "..") cleaned
        else "char_${(rawKey.hashCode().toLong() and 0xFFFF_FFFFL).toString(16)}"
    }

    private fun safeSegment(raw: String, fallback: String): String {
        val cleaned = raw.trim().replace(UNSAFE_KEY_CHARS, "_").trim('_').take(80)
        return if (cleaned.isNotEmpty() && cleaned != "." && cleaned != "..") cleaned else fallback
    }

    fun candidateSessionDir(cacheDir: File, sessionId: String): File =
        File(File(cacheDir, CACHE_SUBDIR), safeSegment(sessionId, "session"))

    fun formalAnchorFile(filesDir: File, bookId: Long, characterKey: String): File {
        require(bookId > 0L) { "bookId must be positive" }
        return File(File(filesDir, "$ANCHORS_SUBDIR/$bookId"), "${safeCharacterKey(characterKey)}.png")
    }

    fun writeCandidateBytes(cacheDir: File, sessionId: String, index: Int, bytes: ByteArray): File {
        require(bytes.isNotEmpty()) { "Candidate image bytes must not be empty" }
        return File(candidateSessionDir(cacheDir, sessionId).apply { mkdirs() }, "candidate-$index.png")
            .also { it.writeBytes(bytes) }
    }

    /** Deletes a single temp session directory safely; never traverses outside `anchor-candidates/`. */
    fun cleanupSessionDir(cacheDir: File, sessionId: String?): Boolean {
        val clean = sessionId?.trim().orEmpty()
        if (clean.isEmpty()) return false
        return runCatching {
            val root = File(cacheDir, CACHE_SUBDIR).canonicalFile
            val target = candidateSessionDir(cacheDir, clean).canonicalFile
            if (target.parentFile != root || !target.exists()) return@runCatching false
            target.deleteRecursively()
        }.getOrDefault(false)
    }

    /** Removes every unselected file inside the session directory (keeps [keepFile] if non-null). */
    fun cleanupUnselectedFiles(cacheDir: File, sessionId: String?, keepFile: File? = null) {
        val clean = sessionId?.trim().orEmpty()
        if (clean.isEmpty()) return
        runCatching {
            val root = File(cacheDir, CACHE_SUBDIR).canonicalFile
            val target = candidateSessionDir(cacheDir, clean).canonicalFile
            if (target.parentFile != root || !target.isDirectory) return@runCatching
            val keepCanonical = keepFile?.canonicalPath
            target.listFiles()?.forEach { child ->
                if (keepCanonical == null || child.canonicalPath != keepCanonical) child.deleteRecursively()
            }
            if (keepCanonical == null) target.deleteRecursively()
        }
    }

    /** Atomically copies the chosen candidate into `filesDir/illustrations/anchors/<bookId>/<safeCharacterKey>.png`, updates [anchorStore], and cleans temp cache. */
    fun commitSelectedAnchor(
        cacheDir: File,
        filesDir: File,
        sessionId: String?,
        bookId: Long,
        characterKey: String,
        characterName: String,
        selectedFile: File,
        anchorStore: CharacterAnchorStore
    ): Result<File> = runCatching {
        require(bookId > 0L) { "bookId must be positive" }
        require(characterKey.isNotBlank()) { "characterKey must not be blank" }
        require(selectedFile.isFile && selectedFile.length() > 0L) { "Selected candidate image file is missing" }
        val dest = formalAnchorFile(filesDir, bookId, characterKey)
        dest.parentFile?.mkdirs()
        val temp = File(dest.parentFile, "${dest.name}.tmp-${UUID.randomUUID()}")
        try {
            selectedFile.inputStream().use { input -> temp.outputStream().use { output -> input.copyTo(output) } }
            if (dest.exists() && !dest.delete()) {
                temp.copyTo(dest, overwrite = true); temp.delete()
            } else if (!temp.renameTo(dest)) {
                temp.copyTo(dest, overwrite = true); temp.delete()
            }
        } catch (err: Throwable) {
            temp.delete(); throw err
        }
        anchorStore.setAnchor(bookId, characterKey, dest.absolutePath, characterName, SOURCE_LABEL_ONE_TAP)
        cleanupSessionDir(cacheDir, sessionId)
        dest
    }

    /** Runs candidate tasks with partial-success tolerance while rethrowing [CancellationException]. */
    internal suspend fun <T> runCandidatesWithPartialSuccess(
        count: Int,
        useSerial: Boolean,
        block: suspend (Int) -> T
    ): Pair<List<T>, Throwable?> {
        suspend fun runSafe(idx: Int): Result<T> = try {
            Result.success(block(idx))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: Throwable) {
            Result.failure(err)
        }
        val results = if (useSerial) (0 until count).map { runSafe(it) }
        else supervisorScope { (0 until count).map { idx -> async { runSafe(idx) } }.awaitAll() }
        return results.mapNotNull { it.getOrNull() } to results.firstNotNullOfOrNull { it.exceptionOrNull() }
    }
}

/**
 * Orchestrates the one-tap character anchor portrait flow: capability check, prompt compilation,
 * 2-candidate generation (auto-serial on single-lane/restricted channels), cancellation + temp cleanup,
 * and atomic commit to the formal anchor store without touching the main gallery database.
 */
class CharacterAnchorGenerationController(
    private val context: Context,
    private val runtime: NovelAiIllustrationRuntime,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow(AnchorGenerationUiState())
    val state: StateFlow<AnchorGenerationUiState> = _state.asStateFlow()
    private var activeJob: Job? = null
    private var activeBookId: Long = -1L
    private var activeLook: LookSpec? = null

    companion object {
        // Dedicated IO scope so temp cleanup never blocks the main thread and survives onCleared().
        private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    fun openForCharacter(bookId: Long, card: UnifiedCharacterCard, look: LookSpec?) {
        if (bookId <= 0L || card.isNarrator) return
        cancelAndCleanupInternal()
        activeBookId = bookId
        activeLook = look
        val anchorPath = card.visualAnchorPath?.takeIf(String::isNotBlank)
        val hasAnchor = anchorPath != null
        _state.value = AnchorGenerationUiState(
            visible = true,
            characterKey = card.characterKey,
            characterName = card.name,
            gender = card.gender,
            permanentAppearance = card.permanentAppearance.ifBlank { card.legacyAppearance },
            defaultOutfit = if (card.outfitCleared) "" else card.defaultOutfit,
            hasExistingAnchor = hasAnchor
        )
        scope.launch(Dispatchers.IO) {
            val verifiedHasAnchor = anchorPath?.let { File(it).isFile } == true
            val assessment = evaluateActiveCapability(bookId)
            _state.update { s ->
                if (!s.visible || s.characterKey != card.characterKey) s
                else s.copy(capability = assessment, hasExistingAnchor = verifiedHasAnchor)
            }
        }
    }

    fun selectFraming(framing: AnchorPortraitFraming) {
        _state.update { s ->
            if (s.phase == AnchorGenerationPhase.PREPARING || s.phase == AnchorGenerationPhase.GENERATING || s.phase == AnchorGenerationPhase.SAVING) s
            else s.copy(framing = framing, compiledSize = framing.sizeString)
        }
    }

    fun selectCandidate(candidateId: String) {
        _state.update { s -> if (s.candidates.any { it.id == candidateId }) s.copy(selectedCandidateId = candidateId) else s }
    }

    fun startGeneration() {
        val snapshot = _state.value
        val bookId = activeBookId
        if (!snapshot.visible || bookId <= 0L || snapshot.characterKey.isBlank()) return
        cancelAndCleanupInternal()
        val sessionId = UUID.randomUUID().toString()
        _state.update {
            it.copy(phase = AnchorGenerationPhase.PREPARING, sessionId = sessionId, progressCompleted = 0,
                progressTotal = CharacterAnchorGenerationStorage.CANDIDATE_COUNT, candidates = emptyList(),
                selectedCandidateId = null, errorMessage = null)
        }
        activeJob = scope.launch(Dispatchers.IO) {
            var completedNormally = false
            try {
                val resolved = runtime.clients.imageGeneration()
                val api = resolved.settings ?: runtime.apiSettings.current()
                val caps = resolved.client.capabilities
                val hasStyleRef = runCatching { runtime.consistency.style(bookId).referenceIds.isNotEmpty() }.getOrDefault(false)
                val assessment = AnchorCapabilityAssessment.evaluate(caps, resolved.label, hasStyleRef)
                val activePreset = runCatching { runtime.stylePresets.activeStyleForBook(bookId) }.getOrNull()
                val look = buildEffectiveLook(snapshot, activeLook)
                val targetSize = if (api.freeTierOnly) {
                    BuiltinShotCompiler.alignNovelAiSize(snapshot.framing.sizeString, freeTierOnly = true)
                } else {
                    snapshot.framing.sizeString
                }
                val compiled = CharacterAnchorPortraitPrompts.compileWithTranslator(
                    look = look, framing = snapshot.framing, stylePreset = activePreset,
                    defaultOutfit = snapshot.defaultOutfit, gender = snapshot.gender,
                    useTagDialect = caps.tags, requestedSize = targetSize
                ) { sourceLook -> BuiltinCharacterDnaSupport.resolveEnglishAppearanceTags(runtime, bookId, snapshot.characterKey, sourceLook) }
                val concurrency = runCatching { runtime.executionSettings.current().imageConcurrency }.getOrDefault(1)
                val useSerial = concurrency <= 1 || api.usesSafeSizeLock()
                ImageGenerationLanes.setConcurrency(concurrency)
                _state.update {
                    it.copy(capability = assessment, phase = AnchorGenerationPhase.GENERATING, compiledSize = compiled.size,
                        usedSerialMode = useSerial, usedChineseFallback = compiled.usedChineseFallback)
                }
                val baseSeed = if (caps.seed) (System.currentTimeMillis() and 0x7FFF_FFFFL) else null
                val (produced, firstError) = generateTwoCandidates(resolved, compiled, stylePresetGenerationParameters(activePreset, api), baseSeed, sessionId, useSerial)
                if (produced.isEmpty()) throw firstError ?: IllegalStateException("No portrait candidate generated")
                completedNormally = true
                _state.update { it.copy(phase = AnchorGenerationPhase.READY, candidates = produced, selectedCandidateId = produced.firstOrNull()?.id, progressCompleted = produced.size) }
            } catch (cancelled: CancellationException) {
                CharacterAnchorGenerationStorage.cleanupSessionDir(context.cacheDir, sessionId)
                _state.update { s -> if (s.sessionId != sessionId) s else s.copy(phase = AnchorGenerationPhase.IDLE, sessionId = null, candidates = emptyList(), selectedCandidateId = null, progressCompleted = 0) }
                throw cancelled
            } catch (err: Exception) {
                if (!completedNormally) CharacterAnchorGenerationStorage.cleanupSessionDir(context.cacheDir, sessionId)
                _state.update { s -> if (s.sessionId != sessionId) s else s.copy(phase = AnchorGenerationPhase.ERROR, sessionId = null, candidates = emptyList(), selectedCandidateId = null, errorMessage = err.message ?: err.javaClass.simpleName) }
            }
        }
    }

    fun cancelGeneration() {
        cancelAndCleanupInternal()
        _state.update { it.copy(phase = AnchorGenerationPhase.IDLE, sessionId = null, candidates = emptyList(), selectedCandidateId = null, progressCompleted = 0, errorMessage = null) }
    }

    fun confirmSelection(onCommitted: (File) -> Unit) {
        val snapshot = _state.value
        val bookId = activeBookId
        val selected = snapshot.candidates.firstOrNull { it.id == snapshot.selectedCandidateId } ?: return
        if (bookId <= 0L || snapshot.phase == AnchorGenerationPhase.SAVING) return
        _state.update { it.copy(phase = AnchorGenerationPhase.SAVING, errorMessage = null) }
        scope.launch(Dispatchers.IO) {
            CharacterAnchorGenerationStorage.commitSelectedAnchor(
                context.cacheDir, context.filesDir, snapshot.sessionId, bookId,
                snapshot.characterKey, snapshot.characterName, File(selected.filePath), CharacterAnchorStore.forContext(context)
            ).onSuccess { dest ->
                _state.value = AnchorGenerationUiState(visible = false)
                withContext(Dispatchers.Main) { onCommitted(dest) }
            }.onFailure { err ->
                _state.update { it.copy(phase = AnchorGenerationPhase.READY, errorMessage = err.message ?: err.javaClass.simpleName) }
            }
        }
    }

    fun dismiss() { cancelAndCleanupInternal(); _state.value = AnchorGenerationUiState(visible = false) }
    fun onCleared() { cancelAndCleanupInternal() }

    private suspend fun generateTwoCandidates(
        resolved: ResolvedImageGeneration,
        compiled: CompiledAnchorPortraitPrompt,
        genParams: RecipeGenerationParameters?,
        baseSeed: Long?,
        sessionId: String,
        useSerial: Boolean
    ): Pair<List<AnchorCandidate>, Throwable?> {
        val count = CharacterAnchorGenerationStorage.CANDIDATE_COUNT
        val progress = AtomicInteger(0)
        suspend fun fetchOne(index: Int): AnchorCandidate {
            val req = ImageRequest(prompt = compiled.positive, negative = compiled.negative,
                seed = baseSeed?.let { it + index * 997L }, size = compiled.size, count = 1, generation = genParams)
            val rawBytes = ImageGenerationLanes.withLane(resolved) {
                resolved.client.materializeImage(resolved.client.generateImages(req).first())
            }
            val stored = runCatching { ImageStorageTranscoder.transcode(rawBytes, ImageStorageQuality.PNG).bytes }.getOrDefault(rawBytes)
            val file = CharacterAnchorGenerationStorage.writeCandidateBytes(context.cacheDir, sessionId, index, stored)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(stored, 0, stored.size, bounds)
            val w = bounds.outWidth.coerceAtLeast(0); val h = bounds.outHeight.coerceAtLeast(0)
            val done = progress.incrementAndGet()
            _state.update { s -> if (s.sessionId == sessionId) s.copy(progressCompleted = done) else s }
            return AnchorCandidate("$sessionId-$index", index, file.absolutePath, w, h, if (w > 0 && h > 0) "${w}×${h}" else compiled.size.replace('x', '×'))
        }
        return CharacterAnchorGenerationStorage.runCandidatesWithPartialSuccess(count, useSerial, ::fetchOne)
    }

    private suspend fun evaluateActiveCapability(bookId: Long): AnchorCapabilityAssessment = try {
        val resolved = runtime.clients.imageGeneration()
        val hasStyleRef = runCatching { runtime.consistency.style(bookId).referenceIds.isNotEmpty() }.getOrDefault(false)
        AnchorCapabilityAssessment.evaluate(resolved.client.capabilities, resolved.label, hasStyleRef)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        AnchorCapabilityAssessment(AnchorChannelCapability.AVATAR_ONLY)
    }

    private fun buildEffectiveLook(state: AnchorGenerationUiState, existing: LookSpec?): LookSpec =
        existing?.copy(natural = existing.natural.ifBlank { state.permanentAppearance }, name = existing.name.ifBlank { state.characterName })
            ?: LookSpec(id = "anchor-preview-${state.characterKey}", characterKey = state.characterKey, name = state.characterName, natural = state.permanentAppearance)

    private fun cancelAndCleanupInternal() {
        activeJob?.cancel(); activeJob = null
        val sessionId = _state.value.sessionId?.takeIf(String::isNotBlank) ?: return
        val cacheDir = context.cacheDir
        cleanupScope.launch { CharacterAnchorGenerationStorage.cleanupSessionDir(cacheDir, sessionId) }
    }
}
