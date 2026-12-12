package com.mozhi.reader.ai.novel

import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.novel.NovelMarkResult

data class ChapterCharacterChange(
    val characterKey: String,
    val acceptDescription: Boolean,
    val acceptAppearance: Boolean,
    val expected: NovelWorkbenchCharacterEntity? = null
)

data class ChapterReviewDecision(
    val expected: com.mozhi.reader.core.database.entity.NovelWorkbenchTaskEntity,
    val changes: List<ChapterCharacterChange>
)

data class ChapterCharacterProposal(
    val existing: NovelWorkbenchCharacterEntity?,
    val name: String,
    val description: String,
    val appearance: String
)

fun chapterCharacterProposals(result: NovelMarkResult, existing: List<NovelWorkbenchCharacterEntity>): List<ChapterCharacterProposal> =
    result.cast.map { candidate ->
        val match = matchWorkbenchCharacter(existing, candidate.name, candidate.aliases)
        ChapterCharacterProposal(match, candidate.name, candidate.about,
            listOf(candidate.looks, candidate.outfit).filter(String::isNotBlank).joinToString(", "))
    }
