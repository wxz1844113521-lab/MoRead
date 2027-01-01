package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.core.media.MaterialParts
import com.mozhi.reader.core.retrieval.ReadingScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first

/**
 * Parallelizes independent IO reads when assembling a chapter context for the illustration studio.
 * Validation of book/chapter existence runs first so missing resources fail fast without spawning work.
 */
internal suspend fun NovelAiIllustrationRuntime.loadHostChapterContextParallel(
    bookId: Long,
    chapterIndex: Int,
    includeSoftCharacters: Boolean,
    isNsfw: Boolean
): HostChapterContext {
    val book = library.getBook(bookId) ?: error("书籍不存在。")
    require(book.removedAt == 0L) { "书籍已移除。" }
    val scope = ReadingScope.upto(chapterIndex, Int.MAX_VALUE)
    require(scope.allowsChapter(chapterIndex)) { "章节不存在或超出范围。" }
    val chapter = library.getChapter(bookId, chapterIndex) ?: error("章节不存在。")

    return coroutineScope {
        val bodyTask = async { library.readChapterTextStrict(bookId, chapter) }
        val looksTask = async { consistency.looks(bookId).filter { lookWithinScope(it, scope) } }
        val appearanceTagsTask = async {
            runCatching { analysisStore.load().appearanceTagsFor(bookId) }.getOrDefault(emptyMap())
        }
        val rawCharactersTask = async { database.novelWorkbenchDao().characters(bookId) }
        val outfitsTask = async {
            database.studioLibraryDao().observeMaterials(bookId).first().filter {
                it.enabled && it.kind == MaterialParts.KIND_OUTFIT
            }.map { outfit ->
                val partsJoined = MaterialParts.joinPartsForState(
                    outfit.kind,
                    MaterialParts.decodeParts(outfit.partsJson),
                    "intact"
                )
                val purePositive = listOf(outfit.positive, partsJoined)
                    .map(String::trim)
                    .filter(String::isNotEmpty)
                    .joinToString(", ")
                HostOutfit(
                    id = outfit.id,
                    name = outfit.name,
                    detail = listOf(outfit.description, purePositive)
                        .filter(String::isNotBlank)
                        .joinToString(", "),
                    positive = purePositive,
                    description = outfit.description.trim()
                )
            }
        }
        val schemesTask = async {
            apiSettings.presets.first().map { preset ->
                HostScheme(
                    preset.id,
                    preset.name,
                    preset.profile.model,
                    preset.profile.size,
                    preset.profile.steps,
                    preset.profile.sampler,
                    preset.profile.scale
                )
            }
        }
        val loreTask = async { augmentedLore(bookId, lore.snapshot(bookId)) }
        val directorTask = async { directorPresets.resolveCurrent(activeSchemeSupportsTags()) }

        val body = bodyTask.await()
        val characters = buildHostCharacters(
            bookId = bookId,
            chapterIndex = chapterIndex,
            entities = rawCharactersTask.await(),
            looks = looksTask.await(),
            scope = scope,
            includeSoftCharacters = includeSoftCharacters,
            storyLooks = storyLooks,
            appearanceTagsByCharacter = appearanceTagsTask.await(),
            isNsfw = isNsfw,
            characterCards = characterCards
        )
        val outfits = outfitsTask.await()
        val schemes = schemesTask.await()
        val loreSnapshot = loreTask.await()
        val director = directorTask.await()
        HostChapterContext(
            chapter.title,
            body,
            scope.readableEnd(chapterIndex, body),
            characters,
            outfits,
            schemes,
            loreSnapshot.entries,
            loreSnapshot.warnings,
            director.name,
            buildList {
                if (characters.isEmpty()) add("当前没有已审核、已锁定且来源可核对的角色外貌，可先生成无人物场景。")
                if (schemes.isEmpty()) add("请先在设置中保存一个生图方案。")
                addAll(loreSnapshot.warnings)
            }
        )
    }
}
