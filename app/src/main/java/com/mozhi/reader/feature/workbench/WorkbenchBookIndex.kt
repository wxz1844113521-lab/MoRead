package com.mozhi.reader.feature.workbench

import com.mozhi.reader.ai.novel.CharacterPortraitLibrary
import com.mozhi.reader.ai.novel.buildCharacterPortraitLibrary
import com.mozhi.reader.core.database.entity.*
import java.util.concurrent.ConcurrentHashMap

internal class WorkbenchBookIndex(
    images: List<IllustrationEntity>,
    uses: List<IllustrationUseEntity>,
    stageAssets: List<StageArtAssetEntity>,
    characters: List<NovelWorkbenchCharacterEntity>,
    chapters: List<ChapterEntity>,
    roles: List<AudiobookRoleEntity>,
    tasks: List<NovelWorkbenchTaskEntity>
) {
    val imagesById = images.associateBy { it.id }
    val usesById = uses.groupBy { it.illustrationId }
    val assetsById = stageAssets.associateBy { it.illustrationId }
    val charactersByKey = characters.associateBy { it.characterKey }
    val chaptersByIndex = chapters.associateBy { it.chapterIndex }
    val rolesById = roles.associateBy { it.id }
    private val portraitUses = uses.filter { it.purpose.startsWith("SPRITE") }.groupBy { it.characterKey }
    private val activeUses = uses.filter { it.current && it.useKey.startsWith("SPRITE:") }
        .groupBy { it.useKey.removePrefix("SPRITE:") }
    private val portraitAssets = stageAssets.filter { it.kind.startsWith("SPRITE") }
        .groupBy { it.name.substringBefore('@') }
    private val portraitTasks = tasks.filter { it.kind.startsWith("SPRITE") }.groupBy { it.assetKey }
    private val portraits = ConcurrentHashMap<String, CharacterPortraitLibrary>()

    fun portraitLibrary(key: String): CharacterPortraitLibrary = portraits.getOrPut(key) {
        val relevantUses = (portraitUses[key].orEmpty() + activeUses[key].orEmpty()).distinct()
        val relevantAssets = portraitAssets[key].orEmpty()
        val relevantTasks = portraitTasks[key].orEmpty()
        val ids = (relevantUses.map { it.illustrationId } + relevantAssets.map { it.illustrationId } +
            relevantTasks.mapNotNull { it.illustrationId }).distinct()
        buildCharacterPortraitLibrary(key, ids.mapNotNull(imagesById::get), relevantUses, relevantAssets, relevantTasks)
    }
}
