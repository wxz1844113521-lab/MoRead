package com.mozhi.reader.feature.reader.characters

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.ImageRecipeCodec
import com.mozhi.reader.ai.novel.NovelWorkbenchRepository
import com.mozhi.reader.core.characteranalysis.AutoAnalysisSettings
import com.mozhi.reader.core.characteranalysis.BookAnalysisState
import com.mozhi.reader.core.characteranalysis.BookAutoAnalysisOverride
import com.mozhi.reader.core.characteranalysis.CharacterSuggestion
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.database.entity.StudioMaterialEntity
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.library.StudioLibraryRepository
import com.mozhi.reader.core.media.MaterialParts
import com.mozhi.reader.core.retrieval.ReadingScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

data class ReaderCharacterLibraryState(
    val characters: List<NovelWorkbenchCharacterEntity> = emptyList(),
    val outfits: List<StudioMaterialEntity> = emptyList(),
    val busy: Boolean = false,
    val ready: Boolean = false,
    val error: String? = null,
    val suggestions: List<CharacterSuggestion> = emptyList(),
    val analysis: BookAnalysisState = BookAnalysisState(),
    val settings: AutoAnalysisSettings = AutoAnalysisSettings(),
    val bookOverride: BookAutoAnalysisOverride? = null,
    val pendingCount: Int = 0,
    val analyzing: Boolean = false,
    val analysisNote: String? = null
)

@HiltViewModel
class ReaderCharacterLibraryViewModel @Inject constructor(
    private val library: LibraryRepository,
    private val workbench: NovelWorkbenchRepository,
    private val consistency: ImageConsistencyRepository,
    private val materials: StudioLibraryRepository,
    private val database: MoReadDatabase,
    private val runtime: NovelAiIllustrationRuntime,
    @ApplicationContext private val context: Context
) : ViewModel() {
    private val mutable = MutableStateFlow(ReaderCharacterLibraryState())
    val state = mutable.asStateFlow()
    private var bookId = -1L
    private var chapterIndex = -1

    fun open(book: Long, chapter: Int) {
        if (bookId == book && chapterIndex == chapter && mutable.value.ready) return
        bookId = book
        chapterIndex = chapter
        execute { refresh() }
        checkAnalysis()
    }

    private suspend fun scope(): ReadingScope {
        val book = library.getBook(bookId) ?: error(context.getString(R.string.nai_library_book_missing))
        require(book.removedAt == 0L) { context.getString(R.string.nai_library_book_removed) }
        val scope = ReadingScope.uptoProgress(book).intersect(ReadingScope.upto(chapterIndex, Int.MAX_VALUE))
        require(chapterIndex >= 0 && scope.allowsChapter(chapterIndex)) { context.getString(R.string.nai_library_unread_chapter) }
        return scope
    }

    private suspend fun refresh() {
        val scope = scope()
        mutable.value = mutable.value.copy(
            characters = workbench.dao.characters(bookId).filter { scope.allowsPosition(it.sinceChapter, 0) },
            outfits = materials.observeMaterials(bookId).first().filter {
                it.bookId == bookId && it.kind == MaterialParts.KIND_OUTFIT
            }, ready = true
        )
        refreshAnalysis()
    }

    private suspend fun refreshAnalysis() {
        runCatching { runtime.characterAnalysis.document() }.onSuccess { document ->
            val pending = document.pendingFor(bookId)
            mutable.value = mutable.value.copy(
                suggestions = pending,
                analysis = document.stateFor(bookId),
                settings = document.settingsFor(bookId),
                bookOverride = document.bookOverrides[bookId],
                pendingCount = pending.size
            )
        }
    }

    fun checkAnalysis() = viewModelScope.launch(Dispatchers.IO) {
        if (bookId < 0 || mutable.value.analyzing) return@launch
        mutable.value = mutable.value.copy(analyzing = true)
        try {
            val allowed = runCatching { runtime.networkAllowsAutoAnalysis() }.getOrDefault(false)
            val outcome = runtime.checkCharacterAnalysis(bookId, allowed)
            mutable.value = mutable.value.copy(analysisNote = if (outcome.ranChapters.isNotEmpty()) {
                context.getString(R.string.nai_analysis_checked, outcome.ranChapters.size, outcome.backlogCount)
            } else if (outcome.deferredByNetwork) {
                context.getString(R.string.nai_analysis_network_deferred)
            } else null)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // Analysis is best-effort background work; profile editing stays usable.
        } finally {
            mutable.value = mutable.value.copy(analyzing = false)
            refreshAnalysis()
        }
    }

    fun reviewSuggestion(id: String, accept: Boolean) {
        if (mutable.value.busy) return
        mutable.value = mutable.value.copy(busy = true, error = null)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val allowed = runCatching { runtime.networkAllowsAutoAnalysis() }.getOrDefault(false)
                val outcome = runtime.characterAnalysis.review(bookId, id, accept, allowed)
                refresh()
                mutable.value = mutable.value.copy(analysisNote = if (outcome.ranChapters.isNotEmpty()) {
                    context.getString(R.string.nai_analysis_checked, outcome.ranChapters.size, outcome.backlogCount)
                } else null)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutable.value = mutable.value.copy(error = error.message ?: error.javaClass.simpleName)
            } finally {
                mutable.value = mutable.value.copy(busy = false)
            }
        }
    }

    fun setGlobalSettings(enabled: Boolean, allowMobile: Boolean) = execute {
        runtime.characterAnalysis.updateSettings(global = AutoAnalysisSettings(enabled, allowMobile))
        refreshAnalysis()
    }

    fun setBookOverride(useOverride: Boolean, enabled: Boolean, allowMobile: Boolean) = execute {
        runtime.characterAnalysis.updateSettings(bookId = bookId,
            override = if (useOverride) BookAutoAnalysisOverride(enabled, allowMobile) else null)
        refreshAnalysis()
    }

    fun saveCharacter(key: String?, name: String, appearance: String, locked: Boolean) = execute {
        val scope = scope()
        require(name.trim().isNotEmpty() && name.trim().length <= 80 && appearance.length <= 12_000) {
            context.getString(R.string.nai_library_character_invalid)
        }
        require(!locked || appearance.isNotBlank()) { context.getString(R.string.nai_library_lock_requires_appearance) }
        database.withTransaction {
            val existing = key?.let { selected -> workbench.dao.characters(bookId).firstOrNull { it.characterKey == selected } }
            require(key == null || existing != null) { context.getString(R.string.nai_library_character_changed) }
            require(existing == null || scope.allowsPosition(existing.sinceChapter, 0)) {
                context.getString(R.string.nai_library_unread_character)
            }
            val id = existing?.characterKey ?: "manual-${UUID.randomUUID()}"
            val currentRow = database.imageConsistencyDao().looks(bookId).firstOrNull {
                it.characterKey == id && it.sinceChapter == chapterIndex
            }
            val currentLook = currentRow?.let {
                runCatching { ImageRecipeCodec.json.decodeFromString<LookSpec>(it.specJson) }.getOrNull()
            }
            require(currentRow == null || currentLook?.source == "manual") {
                context.getString(R.string.nai_library_evidence_protected)
            }
            val person = (existing ?: NovelWorkbenchCharacterEntity(bookId, id, name.trim(),
                sinceChapter = chapterIndex, updatedAt = System.currentTimeMillis())).copy(
                name = name.trim(), appearance = appearance.trim(), confirmed = true,
                appearanceLocked = locked, updatedAt = System.currentTimeMillis())
            workbench.dao.saveCharacter(person)
            consistency.saveLook(bookId, LookSpec(currentLook?.id ?: UUID.randomUUID().toString(), id,
                person.name, sinceChapter = chapterIndex, natural = person.appearance, source = "manual"))
        }
        refresh()
    }

    fun saveOutfit(id: String?, name: String, detail: String, enabled: Boolean) = execute {
        scope()
        require(name.trim().isNotEmpty() && name.trim().length <= 80 && detail.isNotBlank() && detail.length <= 12_000) {
            context.getString(R.string.nai_library_outfit_invalid)
        }
        val existing = id?.let { materials.getMaterial(it) }
        require(id == null || (existing != null && existing.bookId == bookId && existing.kind == MaterialParts.KIND_OUTFIT)) {
            context.getString(R.string.nai_library_outfit_changed)
        }
        val now = System.currentTimeMillis()
        val outfit = existing ?: StudioMaterialEntity(UUID.randomUUID().toString(), bookId, name.trim(),
            kind = MaterialParts.KIND_OUTFIT, createdAt = now, updatedAt = now)
        materials.saveMaterial(outfit.copy(name = name.trim(), description = detail.trim(), enabled = enabled, updatedAt = now))
        refresh()
    }

    private fun execute(action: suspend () -> Unit) {
        if (mutable.value.busy) return
        mutable.value = mutable.value.copy(busy = true, error = null)
        viewModelScope.launch(Dispatchers.IO) {
            try { action() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { mutable.value = mutable.value.copy(error = error.message ?: error.javaClass.simpleName) }
            finally { mutable.value = mutable.value.copy(busy = false) }
        }
    }
}
