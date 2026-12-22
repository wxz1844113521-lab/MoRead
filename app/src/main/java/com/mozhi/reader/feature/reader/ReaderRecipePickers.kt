package com.mozhi.reader.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.feature.illustrationv2.center.providerNameRes
import com.mozhi.reader.ui.components.MoReadBottomSheet

data class ReaderRecipePickerSnapshot(
    val schemes: List<ImageApiPreset> = emptyList(),
    val activeSchemeId: String? = null,
    val stPresets: List<StPresetDocument> = emptyList(),
    val activeStPresetId: String? = null,
    val directorPresets: List<DirectorPreset> = emptyList(),
    val activeDirectorPresetId: String? = null,
    val directorFollowModel: Boolean = true
)

/** In-place paper-ink scheme selector bottom sheet opened from the Quick Illustration Panel. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderSchemePickerSheet(
    schemes: List<ImageApiPreset>,
    activeSchemeId: String?,
    palette: ReaderPalette?,
    onDismiss: () -> Unit,
    onSelectScheme: (ImageApiPreset) -> Unit,
    onManageSchemes: () -> Unit
) {
    val ink = palette?.onBackground ?: MaterialTheme.colorScheme.onSurface
    val muted = palette?.muted ?: MaterialTheme.colorScheme.onSurfaceVariant
    val accent = palette?.accent ?: MaterialTheme.colorScheme.primary
    val hairline = palette?.glassBorder ?: MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)

    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette?.glassStrong ?: MaterialTheme.colorScheme.surface,
        contentColor = ink,
        scrimColor = palette?.scrim ?: BottomSheetDefaults.ScrimColor
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 18.dp)
                .testTag("reader-scheme-picker-sheet"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.v1398_reader_scheme_picker_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = ink
            )
            if (schemes.isEmpty()) {
                Text(
                    text = stringResource(R.string.v1398_reader_scheme_picker_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = muted,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                schemes.forEach { preset ->
                    val selected = preset.id == activeSchemeId
                    val providerLabel = stringResource(providerNameRes(preset.provider))
                    val sizeLabel = preset.profile.size.ifBlank { preset.profile.aspectRatio }
                    val summary = listOf(providerLabel, preset.profile.model, sizeLabel)
                        .filter(String::isNotBlank)
                        .joinToString(" · ")
                    PickerOptionCard(
                        title = preset.name,
                        subtitle = summary,
                        selected = selected,
                        accent = accent,
                        ink = ink,
                        muted = muted,
                        hairline = hairline,
                        tag = "reader-scheme-option-${preset.id}",
                        onClick = { onSelectScheme(preset) }
                    )
                }
            }
            HorizontalDivider(color = hairline, modifier = Modifier.padding(top = 4.dp))
            TextButton(
                onClick = onManageSchemes,
                modifier = Modifier.fillMaxWidth().testTag("reader-scheme-manage")
            ) {
                Icon(Icons.Outlined.Settings, contentDescription = null, modifier = Modifier.size(16.dp), tint = accent)
                Text(
                    text = stringResource(R.string.v1398_reader_scheme_manage),
                    color = accent,
                    modifier = Modifier.padding(start = 6.dp)
                )
            }
        }
    }
}

/** In-place director & ST template switcher opened from the Quick Illustration Panel. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderDirectorPickerSheet(
    snapshot: ReaderRecipePickerSnapshot,
    palette: ReaderPalette?,
    onDismiss: () -> Unit,
    onSelectStPreset: (String?) -> Unit,
    onSelectSingleDirector: (presetId: String?, followModel: Boolean) -> Unit
) {
    val ink = palette?.onBackground ?: MaterialTheme.colorScheme.onSurface
    val muted = palette?.muted ?: MaterialTheme.colorScheme.onSurfaceVariant
    val accent = palette?.accent ?: MaterialTheme.colorScheme.primary
    val hairline = palette?.glassBorder ?: MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)

    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette?.glassStrong ?: MaterialTheme.colorScheme.surface,
        contentColor = ink,
        scrimColor = palette?.scrim ?: BottomSheetDefaults.ScrimColor
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 18.dp)
                .testTag("reader-director-picker-sheet"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.v1398_reader_director_picker_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = ink
            )
            Text(
                text = stringResource(R.string.v1398_reader_director_chapter_group),
                style = MaterialTheme.typography.labelMedium,
                color = muted
            )
            PickerOptionCard(
                title = stringResource(R.string.v139_recipe_mode_builtin),
                subtitle = stringResource(R.string.v1398_reader_director_builtin_sub),
                selected = snapshot.activeStPresetId == null,
                accent = accent,
                ink = ink,
                muted = muted,
                hairline = hairline,
                tag = "reader-director-st-builtin",
                onClick = { onSelectStPreset(null) }
            )
            snapshot.stPresets.forEach { st ->
                PickerOptionCard(
                    title = st.name,
                    subtitle = stringResource(R.string.v1398_reader_director_st_sub),
                    selected = snapshot.activeStPresetId == st.id,
                    accent = accent,
                    ink = ink,
                    muted = muted,
                    hairline = hairline,
                    tag = "reader-director-st-${st.id}",
                    onClick = { onSelectStPreset(st.id) }
                )
            }
            HorizontalDivider(color = hairline, modifier = Modifier.padding(vertical = 4.dp))
            Text(
                text = stringResource(R.string.v1398_reader_director_single_group),
                style = MaterialTheme.typography.labelMedium,
                color = muted
            )
            PickerOptionCard(
                title = stringResource(R.string.dual_director_follow_model),
                subtitle = stringResource(R.string.director_preset_follow),
                selected = snapshot.directorFollowModel,
                accent = accent,
                ink = ink,
                muted = muted,
                hairline = hairline,
                tag = "reader-director-single-follow",
                onClick = { onSelectSingleDirector(null, true) }
            )
            snapshot.directorPresets.forEach { preset ->
                PickerOptionCard(
                    title = preset.name,
                    subtitle = "",
                    selected = !snapshot.directorFollowModel && snapshot.activeDirectorPresetId == preset.id,
                    accent = accent,
                    ink = ink,
                    muted = muted,
                    hairline = hairline,
                    tag = "reader-director-single-${preset.id}",
                    onClick = { onSelectSingleDirector(preset.id, false) }
                )
            }
        }
    }
}

@Composable
private fun PickerOptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    accent: androidx.compose.ui.graphics.Color,
    ink: androidx.compose.ui.graphics.Color,
    muted: androidx.compose.ui.graphics.Color,
    hairline: androidx.compose.ui.graphics.Color,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) accent.copy(alpha = 0.12f) else ink.copy(alpha = 0.04f),
        border = BorderStroke(1.dp, if (selected) accent.copy(alpha = 0.45f) else hairline),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) accent else ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (selected) {
                Icon(Icons.Outlined.Check, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
            }
        }
    }
}
