package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.mozhi.reader.R
import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.lorebook.LoreSource
import com.mozhi.reader.ai.lorebook.SelectiveLogic

@Composable
internal fun loreScopeLabel(scope: LoreScope): String = stringResource(
    when (scope) {
        LoreScope.GLOBAL -> R.string.visual_lore_scope_global
        LoreScope.BOOK -> R.string.visual_lore_scope_book
    }
)

@Composable
internal fun loreLogicLabel(logic: SelectiveLogic): String = stringResource(
    when (logic) {
        SelectiveLogic.AND_ANY -> R.string.visual_lore_logic_and_any
        SelectiveLogic.AND_ALL -> R.string.visual_lore_logic_and_all
        SelectiveLogic.NOT_ANY -> R.string.visual_lore_logic_not_any
        SelectiveLogic.NOT_ALL -> R.string.visual_lore_logic_not_all
    }
)

@Composable
internal fun loreSourceLabel(source: LoreSource): String = stringResource(
    when (source) {
        LoreSource.MANUAL -> R.string.visual_lore_source_manual
        LoreSource.ST_IMPORT -> R.string.visual_lore_source_st_import
        LoreSource.AI_EXTRACT -> R.string.visual_lore_source_ai_extract
    }
)

@Composable
internal fun directorTypeLabel(type: DirectorModelType): String = stringResource(
    when (type) {
        DirectorModelType.TAG -> R.string.director_preset_type_tag
        DirectorModelType.NATURAL_LANGUAGE -> R.string.director_preset_type_natural
    }
)
