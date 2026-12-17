package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.mozhi.reader.R
import com.mozhi.reader.ai.illustrationv2.PromptSourceKind
import com.mozhi.reader.feature.illustrationv2.IllustrationShotUi

/** Builds the 提示词来源 subtitle from the source kinds actually present in this shot. */
@Composable
internal fun promptSourcesSummary(shot: IllustrationShotUi, totalSourceCount: Int): String {
    val kinds = shot.promptSources.map { it.kind }.toSet()
    val kindSummary = buildList {
        if (PromptSourceKind.DIRECTOR_PRESET in kinds) add(stringResource(R.string.iv2_center_prompt_short_director))
        if (PromptSourceKind.LORE_CONSTANT in kinds || PromptSourceKind.LORE_TRIGGERED in kinds || shot.loreHits.isNotEmpty())
            add(stringResource(R.string.iv2_center_prompt_short_lore))
        if (PromptSourceKind.CHARACTER_SNAPSHOT in kinds) add(stringResource(R.string.iv2_center_prompt_short_character))
        if (PromptSourceKind.QUALITY_PREFIX in kinds) add(stringResource(R.string.iv2_center_prompt_short_quality))
        if (PromptSourceKind.USER_OVERRIDE in kinds) add(stringResource(R.string.iv2_center_prompt_short_user))
        if (PromptSourceKind.MODEL_DEFAULT in kinds || PromptSourceKind.NEGATIVE_PRESET in kinds)
            add(stringResource(R.string.iv2_center_prompt_short_negative))
    }.joinToString(" / ")
    return stringResource(R.string.iv2_center_prompt_sources_summary, totalSourceCount) +
        if (kindSummary.isNotEmpty()) " · $kindSummary" else ""
}