package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet
import com.mozhi.reader.ui.components.MoReadWheelSettingRow
import com.mozhi.reader.ui.components.candidateCountWheelOptions
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.feature.illustrationv2.IllustrationCandidateUi
import com.mozhi.reader.feature.illustrationv2.IllustrationImage
import com.mozhi.reader.feature.illustrationv2.IllustrationShotUi
import com.mozhi.reader.feature.illustrationv2.IllustrationStatus
import com.mozhi.reader.feature.illustrationv2.IllustrationVersionUi
import com.mozhi.reader.feature.illustrationv2.ReviewStatus
import com.mozhi.reader.feature.illustrationv2.ShotStatus
import com.mozhi.reader.feature.illustrationv2.host.IllustrationHostState
import com.mozhi.reader.feature.illustrationv2.host.needsSnapshotUpdate

@Composable
internal fun ReviewStage(
    shots: List<IllustrationShotUi>,
    state: IllustrationHostState,
    changed: Boolean,
    running: Boolean,
    onOpen: (String) -> Unit,
    onApprove: (String) -> Unit,
    onAnalyze: (String) -> Unit,
    onApproveAll: () -> Unit,
    onUpdateSnapshot: () -> Unit,
    onNext: () -> Unit
) {
    val reviewable = shots.count { it.canReview }
    val pendingReview = shots.count { it.status == ShotStatus.NEEDS_REVIEW }
    val approved = shots.count { it.status in setOf(ShotStatus.REVIEWED, ShotStatus.CANDIDATE, ShotStatus.ADOPTED) }
    val adopted = shots.count { it.status == ShotStatus.ADOPTED }
    val stale = shots.count { it.review == ReviewStatus.STALE }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(
                    if (adopted > 0) stringResource(R.string.i18n_cleanup_stages_summary_counts, pendingReview, adopted, stale)
                    else stringResource(R.string.iv2_center_review_summary, pendingReview, approved, stale),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (state.error != null) item { CenterBanner(state.error, error = true) }
            if (reviewable > 0 && !running) item {
                Button(onClick = onApproveAll, enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("iv2-approve-all")) {
                    Text(stringResource(R.string.iv2_approve_all, reviewable))
                }
            }
            if (state.session != null && changed) item {
                SnapshotUpdateBanner(onClick = onUpdateSnapshot, enabled = !state.busy)
            }
            if (shots.isEmpty()) item {
                Text(stringResource(R.string.iv2_empty_shots), style = MaterialTheme.typography.bodyMedium)
            }
            items(shots, key = { it.id }) { shot ->
                ShotReviewCard(shot, state.busy, onOpen = { onOpen(shot.id) },
                    onApprove = { onApprove(shot.id) }, onAnalyze = { onAnalyze(shot.id) })
            }
            if (state.adoptMessage != null) item { CenterBanner(state.adoptMessage, error = false) }
        }
        CenterBottomBar {
            Button(onClick = onNext, enabled = shots.any { it.canGenerate } && !running,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("center-next-generate")) {
                Text(stringResource(R.string.iv2_center_step_next_generate))
            }
        }
    }
}

@Composable
private fun SnapshotUpdateBanner(onClick: () -> Unit, enabled: Boolean) {
    Surface(shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth().testTag("center-update-snapshot-banner")) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.i18n_cleanup_snapshot_stale_notice), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.weight(1f))
            TextButton(onClick = onClick, enabled = enabled) { Text(stringResource(R.string.i18n_cleanup_update_snapshot)) }
        }
    }
}

@Composable
private fun ShotReviewCard(shot: IllustrationShotUi, busy: Boolean, onOpen: () -> Unit,
    onApprove: () -> Unit, onAnalyze: () -> Unit) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IllustrationImage(shot.selectedVersion, Modifier.width(84.dp).height(84.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(shot.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    IllustrationStatus(shot)
                }
                Text(shot.anchorLabel, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (shot.description.isNotBlank()) Text(shot.description,
                    style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(enabled = !busy, onClick = onOpen,
                        modifier = Modifier.testTag("center-shot-open-${shot.id}")) {
                        Text(stringResource(R.string.iv2_center_shot_open))
                    }
                    if (shot.canReview) OutlinedButton(enabled = !busy, onClick = onApprove,
                        modifier = Modifier.testTag("iv2-review-${shot.id}")) {
                        Text(stringResource(R.string.iv2_center_shot_approve))
                    }
                    if (shot.canAnalyze) TextButton(enabled = !busy, onClick = onAnalyze) {
                        Text(stringResource(R.string.iv2_center_shot_analyze))
                    }
                }
            }
        }
    }
}

@Composable
internal fun GenerateStage(
    shots: List<IllustrationShotUi>,
    state: IllustrationHostState,
    running: Boolean,
    selectedIds: Set<String>,
    onToggle: (String) -> Unit,
    onCount: (Int) -> Unit,
    onGenerate: (List<String>) -> Unit,
    onPause: () -> Unit,
    onUpdateSnapshot: () -> Unit,
    onNext: () -> Unit,
    onGoReview: () -> Unit = {}
) {
    val plan = centerGenerationPlan(state.session, shots, state.candidateCount)
    val effective = plan?.selected(selectedIds)
    val hasCandidates = shots.any { it.status == ShotStatus.CANDIDATE || it.status == ShotStatus.ADOPTED }
    var showCandidateWheel by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                MoReadWheelSettingRow(
                    title = stringResource(R.string.iv2_candidate_count_label),
                    valueText = stringResource(R.string.pb_wheel_candidate_count_value, state.candidateCount),
                    enabled = !running && !state.busy,
                    onClick = { showCandidateWheel = true },
                    valueTestTag = "iv2-candidate-count-value",
                    modifier = Modifier.testTag("iv2-candidate-count-row")
                )
            }
            if (running) item {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(stringResource(R.string.iv2_center_generate_running), style = MaterialTheme.typography.bodySmall)
            }
            if (state.error != null) item { CenterBanner(state.error, error = true) }
            item {
                Text(stringResource(R.string.iv2_center_generate_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.iv2_center_generate_note), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (plan?.refill == true) item {
                Text(stringResource(R.string.iv2_refill_note), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (plan == null && !running && !state.busy) item {
                Column(Modifier.fillMaxWidth().padding(top = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.iv2_center_generate_empty), style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = onGoReview,
                        modifier = Modifier.testTag("center-generate-go-review")) { Text(stringResource(R.string.i18n_cleanup_go_to_review_stage)) }
                }
            }
            if (plan != null || running) items(shots, key = { it.id }) { shot ->
                val selectable = shot.id in plan?.ids.orEmpty() && !running
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = shot.id in effective?.ids.orEmpty(), enabled = selectable,
                            onCheckedChange = { onToggle(shot.id) })
                        Column(Modifier.weight(1f).padding(start = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(shot.title, style = MaterialTheme.typography.titleSmall)
                            if (shot.description.isNotBlank()) Text(shot.description,
                                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IllustrationStatus(shot)
                    }
                }
            }
            if (state.session != null && state.needsSnapshotUpdate()) item {
                SnapshotUpdateBanner(onClick = onUpdateSnapshot, enabled = !state.busy)
            }
            if (state.adoptMessage != null) item { CenterBanner(state.adoptMessage, error = false) }
        }
        CenterBottomBar {
            if (running) {
                Button(onClick = onPause, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("center-pause")) {
                    Text(stringResource(R.string.iv2_center_generate_pause))
                }
                Text(stringResource(R.string.iv2_resume_note), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Button(onClick = { onGenerate(effective?.ids.orEmpty()) },
                    enabled = effective?.ids.orEmpty().isNotEmpty() && !state.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("center-generate")) {
                    Text(stringResource(R.string.iv2_generation_selected, effective?.ids.orEmpty().size, effective?.total ?: 0))
                }
                if (hasCandidates) TextButton(onClick = onNext, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.iv2_center_step_next_adopt))
                }
            }
        }
    }
    if (showCandidateWheel) {
        MoReadWheelPickerSheet(
            title = stringResource(R.string.pb_wheel_candidate_count_title),
            options = candidateCountWheelOptions(),
            selectedValue = state.candidateCount.coerceIn(1, 4),
            onDismiss = { showCandidateWheel = false },
            onConfirm = { picked ->
                showCandidateWheel = false
                onCount(picked)
            }
        )
    }
}

@Composable
internal fun AdoptStage(
    shots: List<IllustrationShotUi>,
    state: IllustrationHostState,
    onOpen: (String) -> Unit,
    onCandidate: (String, String, Int) -> Unit,
    onAdoptSelected: () -> Unit
) {
    val withCandidates = shots.filter { it.candidates.isNotEmpty() || it.status == ShotStatus.ADOPTED }
    val adoptable = shots.count { it.hasSelectedAdoptableCandidate }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(stringResource(R.string.iv2_center_adopt_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.iv2_center_adopt_hint), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (withCandidates.isEmpty()) item {
                Text(stringResource(R.string.iv2_center_adopt_empty), style = MaterialTheme.typography.bodyMedium)
            }
            items(withCandidates, key = { it.id }) { shot ->
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(shot.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            IllustrationStatus(shot)
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(shot.candidates, key = { "${it.versionId}-${it.index}" }) { candidate ->
                                AdoptCandidateCard(candidate) { onCandidate(shot.id, candidate.versionId, candidate.index) }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(enabled = !state.busy, onClick = { onOpen(shot.id) }) {
                                Text(stringResource(R.string.iv2_center_shot_open) + " ›")
                            }
                        }
                    }
                }
            }
            if (state.adoptMessage != null) item { CenterBanner(state.adoptMessage, error = false) }
            if (state.error != null) item { CenterBanner(state.error, error = true) }
        }
        CenterBottomBar {
            Button(onClick = onAdoptSelected, enabled = adoptable > 0 && !state.busy && !state.adopting,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("iv2-adopt-selected")) {
                Text(stringResource(R.string.iv2_center_adopt_selected, adoptable))
            }
            Text(stringResource(R.string.iv2_adopt_selected_note), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AdoptCandidateCard(candidate: IllustrationCandidateUi, onClick: () -> Unit) {
    val borderColor = if (candidate.selected) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    Column(Modifier.width(142.dp)
        .border(if (candidate.selected) 2.dp else 1.dp, borderColor, RoundedCornerShape(14.dp))
        .clip(RoundedCornerShape(14.dp))
        .background(if (candidate.selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
        .clickable(onClick = onClick)
        .padding(6.dp).testTag("iv2-candidate-${candidate.versionId}-${candidate.index}"),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        IllustrationImage(IllustrationVersionUi("${candidate.versionId}-${candidate.index}", candidate.label,
            candidate.localImagePath, candidate.assetAvailable), Modifier.fillMaxWidth().height(168.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(candidate.label, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
            if (candidate.adopted) {
                Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
                    Text(stringResource(R.string.iv2_body_version), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                }
            }
        }
    }
}

@Composable
internal fun CenterBottomBar(content: @Composable ColumnScope.() -> Unit) {
    Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
    }
}

@Composable
internal fun CenterStageHeader(title: String, count: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (count > 0) Text(count.toString(), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.tertiary)
    }
}

@Composable
internal fun CenterSummaryRow(title: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("›", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun CenterBanner(message: String, error: Boolean) {
    Surface(color = if (error) MaterialTheme.colorScheme.errorContainer
        else MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()) {
        Text(message, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun CenterNeedBook(onOpenSection: (IllustrationCenterSection) -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.iv2_center_need_book), style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ onOpenSection(IllustrationCenterSection.GALLERY) }) {
                Text(stringResource(R.string.iv2_center_go_gallery)) }
            OutlinedButton({ onOpenSection(IllustrationCenterSection.SETTINGS) }) {
                Text(stringResource(R.string.iv2_center_go_settings)) }
        }
    }
}

@Composable
internal fun DraftWarnings(error: String?, blockers: List<String>, notices: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (error != null) CenterBanner(error, error = true)
        if (blockers.isNotEmpty()) CenterBanner(blockers.joinToString("\n"), error = true)
        if (notices.isNotEmpty()) CenterBanner(notices.joinToString("\n"), error = false)
    }
}
