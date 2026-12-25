package com.mozhi.reader.feature.reader.novelvn

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.datastore.NovelArtMode
import com.mozhi.reader.core.datastore.NovelOutfitPolicy
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.ui.components.MoReadSwitchRow
import com.mozhi.reader.ui.components.MoReadWheelOption
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet
import com.mozhi.reader.ui.components.MoReadWheelSettingRow

private enum class VnArtWheelTarget { BACKGROUND, SPRITE, OUTFIT_POLICY }

/** Collapsible paper-ink group for independent VN art generation switches and outfit policy. */
@Composable
internal fun VnArtSwitchesAccordion(
    settings: StageSettings,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onBackgroundModeChange: (NovelArtMode) -> Unit,
    onSpriteModeChange: (NovelArtMode) -> Unit,
    onCgChange: (Boolean) -> Unit,
    onMarkingChange: (Boolean) -> Unit,
    onPregenerateChange: (Boolean) -> Unit,
    onOutfitPolicyChange: (NovelOutfitPolicy) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var activePicker by remember { mutableStateOf<VnArtWheelTarget?>(null) }
    val bgShort = modeShortLabel(settings.novelBackgroundMode)
    val spriteShort = modeShortLabel(settings.novelSpriteMode)
    val cgShort = stringResource(if (settings.novelCg) R.string.vn_art_state_on else R.string.vn_art_state_off)
    val outfitShort = outfitPolicyShortLabel(settings.novelOutfitPolicy)
    val summary = stringResource(R.string.vn_art_switches_summary, bgShort, spriteShort, cgShort, outfitShort)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Surface(
                onClick = onToggleExpanded,
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vn-art-switches-header")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.vn_art_switches_title),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MoReadWheelSettingRow(
                        title = stringResource(R.string.vn_art_bg_title),
                        valueText = modeFullLabel(settings.novelBackgroundMode),
                        onClick = { activePicker = VnArtWheelTarget.BACKGROUND },
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.testTag("vn-art-bg-row")
                    )
                    MoReadWheelSettingRow(
                        title = stringResource(R.string.vn_art_sprite_title),
                        valueText = modeFullLabel(settings.novelSpriteMode),
                        onClick = { activePicker = VnArtWheelTarget.SPRITE },
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.testTag("vn-art-sprite-row")
                    )
                    MoReadWheelSettingRow(
                        title = stringResource(R.string.vn_outfit_policy_title),
                        valueText = outfitPolicyFullLabel(settings.novelOutfitPolicy),
                        onClick = { activePicker = VnArtWheelTarget.OUTFIT_POLICY },
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.testTag("vn-outfit-policy-row")
                    )
                    MoReadSwitchRow(
                        title = stringResource(R.string.vn_art_cg_title),
                        subtitle = stringResource(R.string.vn_art_cg_hint),
                        checked = settings.novelCg,
                        onCheckedChange = onCgChange
                    )
                    MoReadSwitchRow(
                        title = stringResource(R.string.vn_art_mark_title),
                        subtitle = stringResource(R.string.vn_art_mark_hint),
                        checked = settings.novelMarking,
                        onCheckedChange = onMarkingChange
                    )
                    MoReadSwitchRow(
                        title = stringResource(R.string.vn_art_pregen_title),
                        subtitle = stringResource(R.string.vn_art_pregen_hint),
                        checked = settings.novelPregenerateArt,
                        onCheckedChange = onPregenerateChange
                    )
                }
            }
        }
    }

    val modes = listOf(NovelArtMode.OFF, NovelArtMode.VISUAL_NOVEL_ONLY, NovelArtMode.ALWAYS)
    val modeOptions = listOf(
        MoReadWheelOption(0, stringResource(R.string.vn_art_mode_off_full)),
        MoReadWheelOption(1, stringResource(R.string.vn_art_mode_vn_full)),
        MoReadWheelOption(2, stringResource(R.string.vn_art_mode_always_full))
    )
    val policies = listOf(NovelOutfitPolicy.MANUAL, NovelOutfitPolicy.PROTAGONIST_ONLY, NovelOutfitPolicy.ALL_AUTO)
    val policyOptions = listOf(
        MoReadWheelOption(0, stringResource(R.string.vn_outfit_policy_manual), stringResource(R.string.vn_outfit_policy_manual_desc)),
        MoReadWheelOption(1, stringResource(R.string.vn_outfit_policy_protagonist), stringResource(R.string.vn_outfit_policy_protagonist_desc)),
        MoReadWheelOption(2, stringResource(R.string.vn_outfit_policy_all), stringResource(R.string.vn_outfit_policy_all_desc))
    )
    val pickerHint = stringResource(R.string.vn_art_picker_hint)
    when (activePicker) {
        VnArtWheelTarget.BACKGROUND -> MoReadWheelPickerSheet(
            title = stringResource(R.string.vn_art_bg_title),
            options = modeOptions,
            selectedValue = modes.indexOf(settings.novelBackgroundMode).coerceAtLeast(0),
            hint = pickerHint,
            onDismiss = { activePicker = null },
            onConfirm = { index ->
                activePicker = null
                onBackgroundModeChange(modes.getOrElse(index) { NovelArtMode.OFF })
            }
        )
        VnArtWheelTarget.SPRITE -> MoReadWheelPickerSheet(
            title = stringResource(R.string.vn_art_sprite_title),
            options = modeOptions,
            selectedValue = modes.indexOf(settings.novelSpriteMode).coerceAtLeast(0),
            hint = pickerHint,
            onDismiss = { activePicker = null },
            onConfirm = { index ->
                activePicker = null
                onSpriteModeChange(modes.getOrElse(index) { NovelArtMode.OFF })
            }
        )
        VnArtWheelTarget.OUTFIT_POLICY -> MoReadWheelPickerSheet(
            title = stringResource(R.string.vn_outfit_policy_title),
            options = policyOptions,
            selectedValue = policies.indexOf(settings.novelOutfitPolicy).coerceAtLeast(0),
            hint = stringResource(R.string.vn_outfit_policy_picker_hint),
            onDismiss = { activePicker = null },
            onConfirm = { index ->
                activePicker = null
                onOutfitPolicyChange(policies.getOrElse(index) { NovelOutfitPolicy.MANUAL })
            }
        )
        null -> Unit
    }
}

@Composable
private fun modeShortLabel(mode: NovelArtMode): String = stringResource(
    when (mode) {
        NovelArtMode.OFF -> R.string.vn_art_mode_off
        NovelArtMode.VISUAL_NOVEL_ONLY -> R.string.vn_art_mode_vn
        NovelArtMode.ALWAYS -> R.string.vn_art_mode_always
    }
)

@Composable
private fun modeFullLabel(mode: NovelArtMode): String = stringResource(
    when (mode) {
        NovelArtMode.OFF -> R.string.vn_art_mode_off_full
        NovelArtMode.VISUAL_NOVEL_ONLY -> R.string.vn_art_mode_vn_full
        NovelArtMode.ALWAYS -> R.string.vn_art_mode_always_full
    }
)

@Composable
private fun outfitPolicyShortLabel(policy: NovelOutfitPolicy): String = stringResource(
    when (policy) {
        NovelOutfitPolicy.MANUAL -> R.string.vn_outfit_policy_short_manual
        NovelOutfitPolicy.PROTAGONIST_ONLY -> R.string.vn_outfit_policy_short_protagonist
        NovelOutfitPolicy.ALL_AUTO -> R.string.vn_outfit_policy_short_all
    }
)

@Composable
private fun outfitPolicyFullLabel(policy: NovelOutfitPolicy): String = stringResource(
    when (policy) {
        NovelOutfitPolicy.MANUAL -> R.string.vn_outfit_policy_manual
        NovelOutfitPolicy.PROTAGONIST_ONLY -> R.string.vn_outfit_policy_protagonist
        NovelOutfitPolicy.ALL_AUTO -> R.string.vn_outfit_policy_all
    }
)
