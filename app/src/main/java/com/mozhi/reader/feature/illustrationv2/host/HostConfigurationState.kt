package com.mozhi.reader.feature.illustrationv2.host

import com.mozhi.reader.ai.illustrationv2.sessionFingerprint
import com.mozhi.reader.core.illustrationv2.host.hostSelections

fun IllustrationHostState.needsSnapshotUpdate(): Boolean {
    val existing = session ?: return false
    val live = liveInput ?: return true
    val selected = runCatching { existing.input.recipe.hostSelections() }.getOrNull() ?: return true
    return selected != selections || existing.input.schemeId != schemeId ||
        existing.input.recipe.taskInstruction != instruction ||
        sessionFingerprint(existing.input) != sessionFingerprint(live)
}
