package com.mozhi.reader.feature.bookdetail

import android.net.Uri
import androidx.annotation.StringRes
import com.mozhi.reader.ui.requireBookId
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.ai.embedding.BookEmbeddingProgress
import com.mozhi.reader.ai.embedding.EmbeddingProgressTracker
import com.mozhi.reader.core.database.entity.AnnotationEntity
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.BookReadState
import com.mozhi.reader.core.database.entity.BookTagEntity
import com.mozhi.reader.core.database.entity.BookTagRefEntity
import com.mozhi.reader.core.database.entity.BookmarkEntity
import com.mozhi.reader.core.database.entity.ChapterEntity
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.NoteEntity
import com.mozhi.reader.core.database.entity.ReadingDailyEntity
import com.mozhi.reader.core.database.entity.ShelfGroupEntity
import com.mozhi.reader.core.datastore.ReaderImageAsset
import com.mozhi.reader.core.datastore.ReaderImageImporter
import com.mozhi.reader.core.datastore.PendingReaderImage
import com.mozhi.reader.core.datastore.ReaderSettingsRepository
import com.mozhi.reader.ai.media.BookCoverService
import com.mozhi.reader.ai.media.BookCoverGenerationProgress
import com.mozhi.reader.ai.media.OnlineBookCover
import com.mozhi.reader.core.library.AnnotationRepository
import com.mozhi.reader.core.library.AudiobookRepository
import com.mozhi.reader.core.datastore.CompanionAutonomySettings
import com.mozhi.reader.core.library.BookReadSpan
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.library.NoteExporter
import com.mozhi.reader.core.library.NoteRepository
import com.mozhi.reader.core.library.ShelfOrganizationRepository
import com.mozhi.reader.feature.illustrationexport.BookExportCoordinator
import com.mozhi.reader.R
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch


data class BookDetailUiState(
    val book: BookEntity? = null,
    val chapters: List<ChapterEntity> = emptyList(),
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val notes: List<NoteEntity> = emptyList(),
    val annotations: List<AnnotationEntity> = emptyList(),
    val illustrations: List<IllustrationEntity> = emptyList(),
    /** personaId → 角色名，批注列表按作者筛选/署名用。 */
    val personaNames: Map<Long, String> = emptyMap(),
    val totalDurationMs: Long = 0,
    val readingDays: Int = 0,
    val streakDays: Int = 0,
    val durationsByEpochDay: Map<Long, Long> = emptyMap(),
    val imageLibrary: List<ReaderImageAsset> = emptyList(),
    val shelfGroups: List<ShelfGroupEntity> = emptyList(),
    val shelfTags: List<BookTagEntity> = emptyList(),
    val shelfTagRefs: List<BookTagRefEntity> = emptyList(),
    val audiobookReadyChapters: Int = 0,
    val audiobookTotalMillis: Long = 0,
    val audiobookRoleNames: List<String> = emptyList(),
    val embeddingProgress: BookEmbeddingProgress? = null,
    /** 按字符算全书进度所需的累计值；null 时进度环自动回落按章公式。 */
    val readSpan: BookReadSpan? = null,
    /** 段评主动行为开关与本书生效额度，详情页那张「本书随读段评」卡要用。 */
    val autonomy: CompanionAutonomySettings = CompanionAutonomySettings(),
    val description: String = "",
    val isLoading: Boolean = true,
    val isWorking: Boolean = false
) {
    val selectedTags: List<BookTagEntity> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val ids = shelfTagRefs.asSequence().filter { it.bookId == book?.id }.map { it.tagId }.toSet()
        shelfTags.filter { it.id in ids }
    }

    val selectedGroupName: String
        get() = shelfGroups.firstOrNull { it.id == book?.groupId }?.name ?: "未分组"
}

sealed interface BookDetailEvent {
    data class ShowMessage(val message: String) : BookDetailEvent
    data class ShowMessageResource(@StringRes val resourceId: Int, val arguments: List<Any> = emptyList()) : BookDetailEvent

    /** 交给界面 startActivity 的分享意图（笔记导出）。 */
    data class LaunchIntent(val intent: android.content.Intent) : BookDetailEvent
}

internal fun List<ReadingDailyEntity>.streakDays(): Int {
    val today = LocalDate.now().toEpochDay()
    val durationByDay = groupBy(ReadingDailyEntity::epochDay)
        .mapValues { (_, list) -> list.sumOf(ReadingDailyEntity::durationMs) }
    var cursor = if ((durationByDay[today] ?: 0) > 0) today else today - 1
    var streak = 0
    while ((durationByDay[cursor] ?: 0) > 0) {
        streak += 1
        cursor -= 1
    }
    return streak
}
