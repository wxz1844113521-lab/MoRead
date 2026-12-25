package com.mozhi.reader.feature.characters

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.AnchorPortraitFraming
import com.mozhi.reader.ai.media.CharacterAnchorPortraitPrompts
import com.mozhi.reader.ui.components.MoReadBottomSheet
import java.io.File

/**
 * Paper-ink bottom sheet for one-tap character anchor portrait generation:
 * framing toggle, 3-state channel capability notice, progress/cancel, and 2-up candidate picker.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CharacterAnchorGeneratorDialog(
    state: AnchorGenerationUiState,
    onSelectFraming: (AnchorPortraitFraming) -> Unit,
    onStartGeneration: () -> Unit,
    onCancelGeneration: () -> Unit,
    onSelectCandidate: (String) -> Unit,
    onConfirmSelection: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!state.visible) return
    val isBusy = state.phase == AnchorGenerationPhase.PREPARING ||
        state.phase == AnchorGenerationPhase.GENERATING ||
        state.phase == AnchorGenerationPhase.SAVING

    MoReadBottomSheet(
        onDismissRequest = { if (isBusy) onCancelGeneration(); onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 4.dp).testTag("anchor-gen-dialog"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { if (isBusy) onCancelGeneration(); onDismiss() }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.sw_action_close), modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    Text(stringResource(R.string.v142_anchor_gen_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (state.characterName.isNotBlank()) {
                        Text(state.characterName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Text(state.compiledSize.replace('x', '×'), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f))
            AnchorCapabilityBanner(state.capability)
            AnchorFramingSelector(selected = state.framing, enabled = !isBusy, onSelect = onSelectFraming)
            when (state.phase) {
                AnchorGenerationPhase.IDLE -> AnchorIdleSection(state.hasExistingAnchor, onStartGeneration)
                AnchorGenerationPhase.PREPARING, AnchorGenerationPhase.GENERATING -> AnchorProgressSection(state, onCancelGeneration)
                AnchorGenerationPhase.READY, AnchorGenerationPhase.SAVING -> AnchorCandidateSection(state, onSelectCandidate, onStartGeneration, onConfirmSelection)
                AnchorGenerationPhase.ERROR -> AnchorErrorSection(state.errorMessage, onStartGeneration)
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun AnchorIdleSection(hasExistingAnchor: Boolean, onStart: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.36f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.v142_anchor_gen_idle_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            Text(stringResource(R.string.v142_anchor_gen_temp_note), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Button(onClick = onStart, modifier = Modifier.fillMaxWidth().testTag("anchor-gen-start-btn")) {
        Icon(Icons.Outlined.AutoAwesome, null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(if (hasExistingAnchor) R.string.v142_anchor_action_regenerate else R.string.v142_anchor_gen_start))
    }
}

@Composable
private fun AnchorProgressSection(state: AnchorGenerationUiState, onCancel: () -> Unit) {
    val fraction = if (state.progressTotal > 0) (state.progressCompleted.toFloat() / state.progressTotal).coerceIn(0f, 1f) else 0f
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.36f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
            Text(
                text = if (state.phase == AnchorGenerationPhase.PREPARING) stringResource(R.string.v142_anchor_gen_preparing)
                else stringResource(R.string.v142_anchor_gen_progress, state.progressCompleted, state.progressTotal),
                style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium
            )
            if (state.phase == AnchorGenerationPhase.GENERATING) {
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp)))
                if (state.usedSerialMode) {
                    Text(stringResource(R.string.v142_anchor_gen_serial_hint), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            TextButton(onClick = onCancel, modifier = Modifier.testTag("anchor-gen-cancel-btn")) {
                Text(stringResource(R.string.v142_anchor_gen_cancel))
            }
        }
    }
}

@Composable
private fun AnchorCandidateSection(
    state: AnchorGenerationUiState,
    onSelectCandidate: (String) -> Unit,
    onRegenerate: () -> Unit,
    onConfirm: () -> Unit
) {
    val saving = state.phase == AnchorGenerationPhase.SAVING
    if (state.usedChineseFallback) {
        Text(stringResource(R.string.v142_anchor_gen_zh_fallback_note), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        state.candidates.forEachIndexed { idx, candidate ->
            AnchorCandidateCard(candidate, idx, candidate.id == state.selectedCandidateId, !saving, { onSelectCandidate(candidate.id) }, Modifier.weight(1f))
        }
    }
    state.errorMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = onRegenerate, enabled = !saving, modifier = Modifier.weight(1f).testTag("anchor-gen-regenerate-btn")) {
            Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.v142_anchor_gen_regenerate), maxLines = 1)
        }
        Button(onClick = onConfirm, enabled = !saving && state.selectedCandidateId != null, modifier = Modifier.weight(1.35f).testTag("anchor-gen-confirm-btn")) {
            if (saving) {
                CircularProgressIndicator(strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.v142_anchor_gen_saving), maxLines = 1)
            } else {
                Icon(Icons.Outlined.PushPin, null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text(stringResource(R.string.v142_anchor_gen_confirm), maxLines = 1)
            }
        }
    }
}

@Composable
private fun AnchorErrorSection(errorMessage: String?, onRetry: () -> Unit) {
    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f), modifier = Modifier.fillMaxWidth()) {
        Text(errorMessage ?: stringResource(R.string.v142_anchor_gen_error_generic), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(12.dp))
    }
    Button(onClick = onRetry, modifier = Modifier.fillMaxWidth().testTag("anchor-gen-retry-btn")) {
        Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.v142_anchor_gen_retry))
    }
}

@Composable
private fun AnchorCapabilityBanner(assessment: AnchorCapabilityAssessment) {
    val bg = when (assessment.capability) {
        AnchorChannelCapability.NATIVE_FACE_LOCK -> MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
        AnchorChannelCapability.VIBE_FALLBACK -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
        AnchorChannelCapability.AVATAR_ONLY -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val tint = when (assessment.capability) {
        AnchorChannelCapability.NATIVE_FACE_LOCK -> MaterialTheme.colorScheme.primary
        AnchorChannelCapability.VIBE_FALLBACK -> MaterialTheme.colorScheme.secondary
        AnchorChannelCapability.AVATAR_ONLY -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val icon = when (assessment.capability) {
        AnchorChannelCapability.NATIVE_FACE_LOCK -> Icons.Outlined.Verified
        AnchorChannelCapability.VIBE_FALLBACK -> Icons.Outlined.AutoAwesome
        AnchorChannelCapability.AVATAR_ONLY -> Icons.Outlined.Info
    }
    val textRes = when (assessment.capability) {
        AnchorChannelCapability.NATIVE_FACE_LOCK -> R.string.v142_anchor_cap_native
        AnchorChannelCapability.VIBE_FALLBACK -> R.string.v142_anchor_cap_vibe
        AnchorChannelCapability.AVATAR_ONLY -> R.string.v142_anchor_cap_avatar_only
    }
    Surface(
        shape = RoundedCornerShape(10.dp), color = bg, border = BorderStroke(0.5.dp, tint.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth().testTag("anchor-gen-capability-banner")
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            Icon(icon, null, tint = tint, modifier = Modifier.padding(top = 1.dp).size(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(textRes), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                if (assessment.styleRefWillYield) {
                    Text(stringResource(R.string.v142_anchor_cap_style_yield), style = MaterialTheme.typography.labelSmall, color = tint)
                }
            }
        }
    }
}

@Composable
private fun AnchorFramingSelector(selected: AnchorPortraitFraming, enabled: Boolean, onSelect: (AnchorPortraitFraming) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AnchorFramingOption(stringResource(R.string.v142_anchor_framing_bust), stringResource(R.string.v142_anchor_framing_recommended),
            selected == AnchorPortraitFraming.BUST_FACE_LOCK, enabled, { onSelect(AnchorPortraitFraming.BUST_FACE_LOCK) }, Modifier.weight(1f).testTag("anchor-gen-framing-bust"))
        AnchorFramingOption(stringResource(R.string.v142_anchor_framing_full_body), null,
            selected == AnchorPortraitFraming.FULL_BODY_STANDING, enabled, { onSelect(AnchorPortraitFraming.FULL_BODY_STANDING) }, Modifier.weight(1f).testTag("anchor-gen-framing-full"))
    }
}

@Composable
private fun AnchorFramingOption(label: String, badge: String?, selected: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(10.dp),
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.09f) else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(if (selected) 1.dp else 0.5.dp, if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)),
        modifier = modifier
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!badge.isNullOrBlank()) {
                Text(badge, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
            }
        }
    }
}

@Composable
private fun AnchorCandidateCard(candidate: AnchorCandidate, index: Int, selected: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val ratio = CharacterAnchorPortraitPrompts.DEFAULT_WIDTH.toFloat() / CharacterAnchorPortraitPrompts.DEFAULT_HEIGHT.toFloat()
    Surface(
        shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(if (selected) 1.5.dp else 0.5.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = modifier.clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled, onClick = onClick).testTag("anchor-gen-candidate-$index")
    ) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(ratio)) {
                AsyncImage(model = File(candidate.filePath), contentDescription = stringResource(R.string.v142_anchor_gen_candidate_label, index + 1), contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).clip(CircleShape)
                        .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (selected) Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp))
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.v142_anchor_gen_candidate_label, index + 1), style = MaterialTheme.typography.labelSmall, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                Text(candidate.sizeLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
