package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.characteranalysis.CharacterRole
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.illustration.vision.StoryLookPatch

/**
 * Legacy minimalist paper-ink character card kept for compatibility with existing UI preview
 * and architecture regression tests while the center screen adopts [com.mozhi.reader.feature.characters.UnifiedCharacterCardRow].
 */
@Composable
internal fun MinimalCharacterCard(
    character: NovelWorkbenchCharacterEntity,
    role: CharacterRole? = null,
    storyLook: StoryLookPatch? = null,
    onClick: () -> Unit = {}
) {
    val locked = character.appearanceLocked && character.confirmed
    val parsed = appearancePresentation(character.appearance)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth().testTag("minimal-char-card-${character.characterKey}")
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    character.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (role == CharacterRole.PROTAGONIST) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer
                    ) {
                        Text(
                            stringResource(R.string.iv2_center_character_role_badge_protagonist),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }
                if (locked) {
                    Icon(
                        Icons.Outlined.Lock,
                        contentDescription = stringResource(R.string.v133_character_lock_state_locked),
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.78f),
                        modifier = Modifier.size(14.dp).testTag("minimal-char-locked-${character.characterKey}")
                    )
                }
                Spacer(Modifier.weight(1f))
                if (storyLook != null) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f)
                    ) {
                        Text(
                            stringResource(R.string.v1394_char_story_delta_chip),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                        )
                    }
                }
            }
            val summary = parsed.main.ifBlank { parsed.promptTags }.ifBlank {
                stringResource(R.string.nai_library_no_appearance)
            }
            Text(
                summary,
                style = MaterialTheme.typography.bodySmall,
                color = if (character.appearance.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("minimal-char-summary-${character.characterKey}")
            )
        }
    }
}
