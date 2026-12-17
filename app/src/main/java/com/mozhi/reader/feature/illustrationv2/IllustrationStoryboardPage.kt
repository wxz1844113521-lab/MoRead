package com.mozhi.reader.feature.illustrationv2

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
fun IllustrationStoryboardPage(state: IllustrationStoryboardState, actions: IllustrationActions,
    modifier: Modifier = Modifier) {
    MoReadSecondaryPage(title = stringResource(R.string.iv2_storyboard), onBack = actions::onBack,
        modifier = modifier, bottomBar = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (state.canAdoptSelected) IllustrationFooter(
                    stringResource(R.string.iv2_adopt_selected, state.adoptableShots.size),
                    enabled = state.canAdoptSelected, tag = "iv2-adopt-selected",
                    onClick = actions::onAdoptSelected,
                    supporting = stringResource(R.string.iv2_adopt_selected_note))
                if (state.canPause || state.canResume) IllustrationFooter(
                    stringResource(if (state.running) R.string.iv2_pause else R.string.iv2_resume),
                    enabled = if (state.running) state.canPause else state.canResume,
                    tag = "iv2-queue-action",
                    onClick = if (state.running) actions::onPause else actions::onResumeNotStarted,
                    supporting = stringResource(R.string.iv2_resume_note)
                )
            }
        }) {
        item {
            Text(state.chapterTitle, style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(vertical = 8.dp))
            Text(workbenchStageText(state.shots), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (state.pendingSuggestions > 0) item {
            Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.iv2_pending_suggestions_banner, state.pendingSuggestions),
                        Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = actions::onOpenCharacterInbox) {
                        Text(stringResource(R.string.iv2_pending_suggestions_action))
                    }
                }
            }
        }
        item {
            MoReadSection(title = stringResource(R.string.iv2_story_overview)) {
                IllustrationLink(stringResource(R.string.iv2_cast), state.castSummary, actions::onOpenCharacters)
                IllustrationLink(state.settings.scheme.ifBlank { stringResource(R.string.iv2_scheme) },
                    listOf(state.settings.model, state.settings.dimensions).filter(String::isNotBlank).joinToString(" · "),
                    actions::onOpenSettings)
                IllustrationLink(stringResource(R.string.iv2_rules), state.rules.title, actions::onOpenRules)
            }
        }
        item {
            MoReadSection(title = stringResource(R.string.iv2_candidate_count_label)) {
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 4).forEach { count ->
                        FilterChip(selected = state.candidateCount == count,
                            onClick = { actions.onCandidateCountChange(count) },
                            label = { Text("×$count") },
                            modifier = Modifier.testTag("iv2-candidate-count-$count"))
                    }
                }
            }
        }
        if (state.canApproveAll) item {
            OutlinedButton(onClick = actions::onApproveAll,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("iv2-approve-all")) {
                Text(stringResource(R.string.iv2_approve_all, state.reviewableCount))
            }
        }
        if (state.notices.isNotEmpty()) item { IllustrationNotices(state.notices) }
        if (state.rules.warnings.isNotEmpty()) item { IllustrationNotices(state.rules.warnings) }
        if (state.shots.isEmpty()) item {
            MoReadSection(title = stringResource(R.string.iv2_shots)) {
                Text(stringResource(R.string.iv2_empty_shots), Modifier.padding(16.dp))
            }
        }
        items(state.shots, key = { it.id }) { shot -> ShotRow(shot, actions) }
    }
}

@Composable
private fun workbenchStageText(shots: List<IllustrationShotUi>): String {
    val stage = when {
        shots.isEmpty() -> R.string.iv2_stage_select
        shots.any { it.status == ShotStatus.NOT_STARTED || it.status == ShotStatus.ANALYZING } -> R.string.iv2_stage_review
        shots.any { it.status == ShotStatus.REVIEWED || it.status == ShotStatus.GENERATING } -> R.string.iv2_stage_generate
        shots.any { it.status == ShotStatus.CANDIDATE } -> R.string.iv2_stage_adopt
        shots.all { it.status == ShotStatus.ADOPTED } -> R.string.iv2_stage_adopt
        else -> R.string.iv2_stage_review
    }
    return stringResource(R.string.iv2_stage_select) + " › " + stringResource(R.string.iv2_stage_split) + " › " +
        stringResource(R.string.iv2_stage_review) + " › " + stringResource(R.string.iv2_stage_generate) + " › " +
        stringResource(R.string.iv2_stage_adopt) + "  ·  " + stringResource(stage)
}

@Composable
private fun ShotRow(shot: IllustrationShotUi, actions: IllustrationActions) {
    MoReadSection {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IllustrationImage(shot.selectedVersion, Modifier.size(92.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(shot.title, style = MaterialTheme.typography.titleMedium)
                Text(shot.anchorLabel, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                IllustrationStatus(shot)
                if (shot.description.isNotBlank()) Text(shot.description,
                    style = MaterialTheme.typography.bodySmall, maxLines = 2)
                TextButton(onClick = { actions.onOpenShot(shot.id) }, modifier = Modifier.heightIn(min = 44.dp)) {
                    Text(stringResource(R.string.iv2_open_shot))
                }
            }
        }
        if (shot.pendingAdoption) TextButton(onClick = { actions.onResolvePendingAdoption(shot.id) }) {
            Text(stringResource(R.string.iv2_host_reconcile))
        } else if (shot.status == ShotStatus.UNKNOWN) TextButton(
            onClick = { actions.onRetryUnknown(shot.id) },
            modifier = Modifier.testTag("iv2-retry-unknown-new-version")
        ) {
            Text(stringResource(R.string.iv2_unknown_action))
        }
    }
}
