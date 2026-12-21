package com.mozhi.reader.feature.reader

import com.mozhi.reader.ai.illustrationv2.ShotStatus
import com.mozhi.reader.ai.media.NsfwPromptSanitizer
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.dao.AiProviderDao
import com.mozhi.reader.core.database.entity.AiModelType
import com.mozhi.reader.core.illustrationv2.host.HostChapterContext
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.UncensoredPromptSettingsStore
import com.mozhi.reader.feature.illustrationv2.center.IllustrationRecipeBarState
import com.mozhi.reader.feature.illustrationv2.center.stylePresetName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

data class QuickPanelLiveSnapshot(
    val recipe: IllustrationRecipeBarState = IllustrationRecipeBarState(),
    val shots: List<QuickPanelShotItem> = emptyList()
)

internal suspend fun resolveUncensoredPromptLabel(
    providerDao: AiProviderDao,
    providerId: Long?,
    modelName: String
): String? {
    if (providerId == null || modelName.isBlank()) return null
    val provider = providerDao.getProvider(providerId) ?: return null
    val model = providerDao.findModel(providerId, modelName, AiModelType.CHAT)
        ?: providerDao.getModels(providerId).firstOrNull { it.modelName == modelName }
        ?: return null
    return "${provider.name} · ${model.modelName}"
}

internal fun buildDirectCharacterChips(
    context: HostChapterContext,
    excerpt: String,
    isNsfw: Boolean,
    existing: List<SelectionDirectCharacterChip>?
): List<SelectionDirectCharacterChip> {
    val prevByKey = existing?.associateBy { it.key }
    return context.characters.map { ch ->
        val matched = (listOf(ch.name, ch.key) + ch.aliases)
            .map(String::trim)
            .filter(String::isNotEmpty)
            .any { excerpt.contains(it, ignoreCase = true) }
        val look = ch.appearances.firstOrNull()
        val raw = look?.natural.orEmpty().ifBlank { look?.tags.orEmpty() }
        val stripped = isNsfw && raw.isNotBlank() &&
            NsfwPromptSanitizer.stripWardrobeTokens(raw, tags = !raw.any { it.code >= 0x4E00 }) != raw
        SelectionDirectCharacterChip(
            key = ch.key,
            name = ch.name,
            selected = prevByKey?.get(ch.key)?.selected ?: matched,
            wardrobeStripped = stripped
        )
    }
}

internal suspend fun fetchQuickPanelLiveSnapshot(
    runtime: NovelAiIllustrationRuntime,
    apiSettings: ImageApiSettingsStore,
    uncensoredSettings: UncensoredPromptSettingsStore,
    providerDao: AiProviderDao,
    database: MoReadDatabase,
    bookId: Long,
    chapterIndex: Int
): QuickPanelLiveSnapshot = withContext(Dispatchers.IO) {
    val stPreset = runtime.stDirectorPresets.activePreset()
    val styleState = runtime.stylePresets.load()
    val activeStyle = styleState.activeStyleForBook(bookId)
    val presets = apiSettings.presets.first()
    val activePresetId = apiSettings.current().activePresetId
    val activeScheme = activePresetId?.let { id -> presets.firstOrNull { it.id == id } }
        ?: presets.firstOrNull()
    val uncensored = uncensoredSettings.current()
    val uncensoredName = resolveUncensoredPromptLabel(
        providerDao, uncensored.uncensoredProviderId, uncensored.uncensoredModelName
    )
    val charCount = database.novelWorkbenchDao().characters(bookId).count { it.confirmed }
    val session = runtime.sessions.store.load().sessions
        .filter { it.input.bookId == bookId && it.input.chapterIndex == chapterIndex }
        .maxByOrNull { it.updatedAt }
    val shots = session?.shots?.sortedBy { it.order }?.map { shot ->
        val activeVer = shot.versions.firstOrNull { it.id == shot.activeVersionId }
        val firstPassage = session.input.passages.firstOrNull { it.id in shot.passageIds }
        val status = when (shot.status) {
            ShotStatus.ADOPTED -> QuickPanelShotStatus.ADOPTED
            ShotStatus.CANDIDATE -> QuickPanelShotStatus.CANDIDATE
            ShotStatus.QUEUED, ShotStatus.REQUESTING, ShotStatus.ADOPTING -> QuickPanelShotStatus.GENERATING
            ShotStatus.FAILED, ShotStatus.UNKNOWN, ShotStatus.ANCHOR_EXPIRED -> QuickPanelShotStatus.FAILED
            else -> QuickPanelShotStatus.PLANNED
        }
        val imgPath = activeVer?.asset?.path ?: activeVer?.candidateAssets()?.firstOrNull()?.path
        QuickPanelShotItem(
            id = shot.id,
            order = shot.order,
            status = status,
            summary = shot.summary.ifBlank { firstPassage?.text?.take(60).orEmpty() },
            error = activeVer?.error.orEmpty(),
            charOffset = firstPassage?.startOffset ?: 0,
            imagePath = imgPath
        )
    }.orEmpty()
    QuickPanelLiveSnapshot(
        recipe = IllustrationRecipeBarState(
            isStPresetMode = stPreset != null,
            modeLabel = stPreset?.name.orEmpty(),
            styleName = activeStyle?.let { stylePresetName(it) }.orEmpty(),
            schemeName = activeScheme?.name.orEmpty(),
            characterCount = charCount,
            uncensoredModelName = uncensoredName,
            hasStyleWarning = activeStyle == null,
            hasSchemeWarning = activeScheme == null
        ),
        shots = shots
    )
}
