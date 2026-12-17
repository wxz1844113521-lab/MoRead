package com.mozhi.reader.feature.illustrationv2

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ui.components.MoReadSecondaryPage
import com.mozhi.reader.ui.components.MoReadSection

@Composable
fun IllustrationCharactersPage(state: IllustrationCharactersState, actions: IllustrationActions,
    modifier: Modifier = Modifier) {
    MoReadSecondaryPage(title = stringResource(R.string.iv2_character_outfit),
        subtitle = state.chapterTitle, onBack = actions::onBack, modifier = modifier) {
        item {
            TextButton(onClick = actions::onManageCharacterLibrary, enabled = state.editable,
                modifier = Modifier.testTag("iv2-manage-character-library")) {
                Text(stringResource(R.string.iv2_host_character_library))
            }
        }
        if (state.notices.isNotEmpty()) item { IllustrationNotices(state.notices) }
        if (state.characters.isEmpty()) item {
            MoReadSection { Text(stringResource(R.string.iv2_empty_characters), Modifier.padding(16.dp)) }
        }
        items(state.characters, key = { it.id }) { character ->
            MoReadSection(title = character.name) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.iv2_in_scene), Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall)
                        Checkbox(checked = character.selected, enabled = state.editable,
                            onCheckedChange = { actions.onCharacterSelected(character.id, it) })
                    }
                    Text(stringResource(R.string.iv2_fixed_appearance), style = MaterialTheme.typography.titleSmall)
                    if (character.appearances.isEmpty()) Text(stringResource(R.string.iv2_no_appearance),
                        style = MaterialTheme.typography.bodySmall)
                    character.appearances.forEach { appearance ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = appearance.id == character.selectedAppearanceId,
                                enabled = state.editable,
                                onClick = { actions.onAppearanceSelected(character.id, appearance.id) })
                            Column(Modifier.weight(1f)) {
                                Text(appearance.name, style = MaterialTheme.typography.bodyMedium)
                                Text(appearance.detail, style = MaterialTheme.typography.bodySmall)
                                Text(stringResource(if (appearance.locked) R.string.iv2_locked else R.string.iv2_unlocked),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    HorizontalDivider()
                    Text(stringResource(R.string.iv2_outfit_archive), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.iv2_current_outfit_note), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (character.outfits.isEmpty()) Text(stringResource(R.string.iv2_no_outfits),
                        style = MaterialTheme.typography.bodySmall)
                    character.outfits.forEach { outfit ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = outfit.id == character.currentOutfitId, enabled = state.editable,
                                onClick = { actions.onOutfitSelected(character.id, outfit.id) })
                            Column(Modifier.weight(1f)) {
                                Text(outfit.name, style = MaterialTheme.typography.bodyMedium)
                                Text(outfit.detail, style = MaterialTheme.typography.bodySmall)
                                if (outfit.id == character.currentOutfitId) Text(stringResource(R.string.iv2_current_outfit),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary)
                            }
                        }
                    }
                }
            }
        }
    }
}
