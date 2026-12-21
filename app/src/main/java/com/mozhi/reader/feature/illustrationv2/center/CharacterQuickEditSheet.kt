package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.NsfwPromptSanitizer
import com.mozhi.reader.ui.components.MoReadBottomSheet

data class CharacterQuickEditDraft(
    val characterKey: String,
    val name: String,
    val appearanceZh: String = "",
    val tagsEn: String = "",
    val outfit: String = "",
    val locked: Boolean = false
)

/** In-place bottom sheet for quickly editing a character's Chinese/English appearance and outfit. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CharacterQuickEditSheet(
    draft: CharacterQuickEditDraft,
    onDismiss: () -> Unit,
    onSave: (CharacterQuickEditDraft) -> Unit
) {
    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        CharacterQuickEditContent(
            draft = draft,
            onDismiss = onDismiss,
            onSave = onSave
        )
    }
}

@Composable
fun CharacterQuickEditContent(
    draft: CharacterQuickEditDraft,
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit,
    onSave: (CharacterQuickEditDraft) -> Unit
) {
    var appearanceZh by remember(draft.characterKey) { mutableStateOf(draft.appearanceZh) }
    var tagsEn by remember(draft.characterKey) { mutableStateOf(draft.tagsEn) }
    var outfit by remember(draft.characterKey) { mutableStateOf(draft.outfit) }
    var strippedNotice by remember(draft.characterKey) { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .testTag("character-quick-edit-sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.v139_char_edit_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = draft.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (draft.locked) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Row(
                                Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Outlined.Lock, null, Modifier.size(12.dp))
                                Text(
                                    stringResource(R.string.v139_char_edit_locked),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Outlined.Close, stringResource(R.string.i18n_cleanup_close))
            }
        }

        OutlinedTextField(
            value = appearanceZh,
            onValueChange = { appearanceZh = it },
            label = { Text(stringResource(R.string.v139_char_edit_appearance_zh)) },
            minLines = 2,
            maxLines = 4,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().testTag("char-edit-zh")
        )

        OutlinedTextField(
            value = tagsEn,
            onValueChange = { tagsEn = it; strippedNotice = false },
            label = { Text(stringResource(R.string.v139_char_edit_tags_en)) },
            minLines = 2,
            maxLines = 4,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().testTag("char-edit-en")
        )

        OutlinedTextField(
            value = outfit,
            onValueChange = { outfit = it; strippedNotice = false },
            label = { Text(stringResource(R.string.v139_char_edit_outfit)) },
            minLines = 1,
            maxLines = 3,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().testTag("char-edit-outfit")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = {
                    tagsEn = NsfwPromptSanitizer.stripWardrobeTokens(tagsEn, tags = true)
                    appearanceZh = NsfwPromptSanitizer.stripWardrobeTokens(appearanceZh, tags = false)
                    outfit = ""
                    strippedNotice = true
                },
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.testTag("char-edit-strip-outfit")
            ) {
                Icon(Icons.Outlined.AutoFixHigh, null)
                Text(
                    stringResource(R.string.v139_char_edit_strip_outfit),
                    modifier = Modifier.padding(start = 6.dp)
                )
            }
        }

        if (strippedNotice) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.v139_char_edit_strip_done),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.v139_char_edit_cancel))
            }
            Button(
                onClick = {
                    onSave(
                        draft.copy(
                            appearanceZh = appearanceZh.trim(),
                            tagsEn = tagsEn.trim(),
                            outfit = outfit.trim()
                        )
                    )
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1.4f).heightIn(min = 48.dp).testTag("char-edit-save")
            ) {
                Text(stringResource(R.string.v139_char_edit_save), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
