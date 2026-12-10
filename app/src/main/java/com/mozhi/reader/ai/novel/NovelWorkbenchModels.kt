package com.mozhi.reader.ai.novel

import com.mozhi.reader.core.database.dao.WorkbenchTaskCount
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.IllustrationUseEntity
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.database.entity.NovelWorkbenchTaskEntity
import com.mozhi.reader.core.database.entity.StageArtAssetEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import com.mozhi.reader.ai.client.AiClientException
import java.io.IOException

@Serializable
data class WorkbenchCandidate(
    val bookId: Long, val chapterIndex: Int? = null, val charOffset: Int? = null,
    val sourceText: String = "", val prompt: String, val imagePath: String,
    val mediaType: String? = null, val pixelWidth: Int = 0, val pixelHeight: Int = 0,
    val recipeJson: String = "", val castKeys: String = "[]", val textAnchorJson: String = "", val createdAt: Long, val displayName: String = ""
) {
    fun entity() = IllustrationEntity(bookId = bookId, chapterIndex = chapterIndex, charOffset = charOffset,
        sourceText = sourceText, prompt = prompt, imagePath = imagePath, mediaType = mediaType,
        pixelWidth = pixelWidth, pixelHeight = pixelHeight, recipeJson = recipeJson,
        castKeys = castKeys, textAnchorJson = textAnchorJson, createdAt = createdAt, displayName = displayName)
    fun encode(): String = json.encodeToString(serializer(), this)
    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun from(image: IllustrationEntity) = WorkbenchCandidate(image.bookId, image.chapterIndex, image.charOffset,
            image.sourceText, image.prompt, image.imagePath, image.mediaType, image.pixelWidth, image.pixelHeight,
            image.recipeJson, image.castKeys, image.textAnchorJson, image.createdAt, image.displayName)
        fun decode(raw: String): WorkbenchCandidate? = runCatching { json.decodeFromString(serializer(), raw) }.getOrNull()
    }
}

data class WorkbenchCounts(val done: Int, val review: Int, val failed: Int, val waiting: Int, val running: Int) {
    val total: Int get() = done + review + failed + waiting + running
    val fraction: Float get() = if (total == 0) 0f else (done + review + failed).toFloat() / total
    companion object {
        fun fromBatches(rows: List<WorkbenchTaskCount>): WorkbenchCounts {
            fun count(vararg statuses: String) = rows.filter { it.status in statuses }.sumOf { it.count }
            return WorkbenchCounts(count("DONE", "DISMISSED"), count("REVIEW"), count("FAILED", "UNKNOWN", "BLOCKED"), count("PENDING", "PAUSED"), count("RUNNING"))
        }
        fun of(tasks: List<NovelWorkbenchTaskEntity>) = WorkbenchCounts(
            tasks.count { it.status in setOf("DONE", "DISMISSED") }, tasks.count { it.status == "REVIEW" },
            tasks.count { it.status in setOf("FAILED", "UNKNOWN", "BLOCKED") }, tasks.count { it.status in setOf("PENDING", "PAUSED") },
            tasks.count { it.status == "RUNNING" })
    }
}

internal fun workbenchNames(name: String, aliases: String): Set<String> =
    (listOf(name) + aliases.split(',', '，', ';', '；')).map { it.trim().lowercase() }.filter(String::isNotBlank).toSet()

/** Ambiguous alias collisions stay unresolved; array position is never an identity. */
internal fun matchWorkbenchCharacter(
    people: List<NovelWorkbenchCharacterEntity>, name: String, aliases: String
): NovelWorkbenchCharacterEntity? {
    people.singleOrNull { it.characterKey == name }?.let { return it }
    val names = workbenchNames(name, aliases)
    return people.filter { workbenchNames(it.name, it.aliases).intersect(names).isNotEmpty() }.singleOrNull()
}

/** Bulk retry must never resend an unconfirmed, possibly billed request. */
internal fun NovelWorkbenchTaskEntity.canRetry(explicitTaskId: String?): Boolean =
    if (explicitTaskId == null) status == "FAILED"
    else id == explicitTaskId && status in setOf("FAILED", "UNKNOWN")

internal fun isWorkbenchRequestOutcomeUnknown(error: Exception): Boolean = when (error) {
    is IOException, is AiClientException.Timeout, is AiClientException.Network,
    is AiClientException.Empty, is AiClientException.Malformed -> true
    is AiClientException.Http -> error.code >= 500
    is AiClientException.FallbackExhausted -> isWorkbenchRequestOutcomeUnknown(error.fallback ?: error.original)
    else -> false
}

/** Finished batches belong to history; completed slots still count within a batch awaiting attention. */
internal fun activeWorkbenchBatches(rows: List<WorkbenchTaskCount>): Map<String, List<WorkbenchTaskCount>> =
    rows.groupBy { it.batchId }.filterValues { counts -> counts.any {
        it.status in setOf("PENDING", "PAUSED", "RUNNING", "REVIEW", "FAILED", "UNKNOWN", "BLOCKED")
    } }

data class CharacterPortraitEntry(
    val image: IllustrationEntity,
    val isCurrent: Boolean,
    val purpose: String,
    val chapters: List<Int>
)

data class CharacterPortraitLibrary(
    val current: IllustrationEntity?,
    val saved: List<CharacterPortraitEntry>,
    val pending: List<Pair<NovelWorkbenchTaskEntity, WorkbenchCandidate>>
) {
    val totalCount: Int get() = saved.size + pending.size
}

/** Collect a character's active portrait, preserved history portraits, and unreviewed candidates. */
fun buildCharacterPortraitLibrary(
    characterKey: String,
    images: List<IllustrationEntity>,
    uses: List<IllustrationUseEntity>,
    stageAssets: List<StageArtAssetEntity>,
    tasks: List<NovelWorkbenchTaskEntity>
): CharacterPortraitLibrary {
    val byId = images.associateBy { it.id }
    val activeId = uses.firstOrNull {
        it.useKey == "SPRITE:$characterKey" && it.current
    }?.illustrationId ?: stageAssets.firstOrNull {
        it.kind == "SPRITE" && it.name == characterKey
    }?.illustrationId?.takeIf { it in byId }

    val relevantUses = uses.filter {
        it.characterKey == characterKey && it.purpose.startsWith("SPRITE")
    }
    val relevantAssets = stageAssets.filter {
        it.kind.startsWith("SPRITE") && (it.name == characterKey || it.name.startsWith("$characterKey@"))
    }
    val relevantTasks = tasks.filter {
        it.kind.startsWith("SPRITE") && it.assetKey == characterKey
    }

    val savedIds = (
        relevantUses.map { it.illustrationId } +
            relevantAssets.map { it.illustrationId } +
            relevantTasks.filter { it.status == "DONE" }.mapNotNull { it.illustrationId }
        ).distinct()

    val saved = savedIds.mapNotNull { id -> byId[id] }
        .map { image ->
            val imageUses = relevantUses.filter { it.illustrationId == image.id }
            val purpose = imageUses.firstOrNull { it.purpose == "SPRITE_OUTFIT" }?.purpose
                ?: relevantAssets.firstOrNull { it.illustrationId == image.id }?.kind
                ?: imageUses.firstOrNull()?.purpose
                ?: "SPRITE"
            val chapters = imageUses.filter { it.current && it.chapterIndex != null }
                .mapNotNull { it.chapterIndex }
                .distinct()
                .sorted()
            CharacterPortraitEntry(
                image = image,
                isCurrent = image.id == activeId,
                purpose = purpose,
                chapters = chapters
            )
        }
        .sortedWith(
            compareByDescending<CharacterPortraitEntry> { it.isCurrent }
                .thenByDescending { it.image.createdAt }
                .thenByDescending { it.image.id }
        )

    val pending = relevantTasks
        .filter { it.status == "REVIEW" }
        .sortedByDescending { it.updatedAt }
        .mapNotNull { task -> WorkbenchCandidate.decode(task.candidateJson)?.let { task to it } }

    val current = saved.firstOrNull { it.isCurrent }?.image
    return CharacterPortraitLibrary(current = current, saved = saved, pending = pending)
}
