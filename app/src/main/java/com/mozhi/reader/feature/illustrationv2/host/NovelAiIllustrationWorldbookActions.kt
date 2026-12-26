package com.mozhi.reader.feature.illustrationv2.host

import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope

/**
 * Worldbook group and quick-toggle actions for [NovelAiIllustrationViewModel], extracted to keep
 * the main ViewModel file compact under governance limits.
 */
fun NovelAiIllustrationViewModel.setLoreConstant(id: String, isConstant: Boolean) =
    mutateLore { it.setConstant(id, isConstant) }

fun NovelAiIllustrationViewModel.createWorldbook(name: String, scope: LoreScope, bookId: Long? = null) =
    mutateLore { it.createWorldbook(name = name, scope = scope, bookId = bookId) }

fun NovelAiIllustrationViewModel.importWorldbook(
    name: String,
    scope: LoreScope,
    bookId: Long? = null,
    entries: List<LoreEntry>,
    description: String = "",
    enabled: Boolean = true
) = mutateLore {
    it.importWorldbook(
        name = name,
        scope = scope,
        bookId = bookId,
        entries = entries,
        description = description,
        enabled = enabled
    )
}

fun NovelAiIllustrationViewModel.setWorldbookEnabled(worldbookId: String, enabled: Boolean) =
    mutateLore { it.setWorldbookEnabled(worldbookId, enabled) }

fun NovelAiIllustrationViewModel.setWorldbookEntriesEnabled(worldbookId: String, enabled: Boolean) =
    mutateLore { it.setWorldbookEntriesEnabled(worldbookId, enabled) }

fun NovelAiIllustrationViewModel.renameWorldbook(worldbookId: String, name: String) =
    mutateLore { it.renameWorldbook(worldbookId, name) }

fun NovelAiIllustrationViewModel.deleteWorldbook(worldbookId: String) =
    mutateLore { it.deleteWorldbook(worldbookId) }
