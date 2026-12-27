package com.mozhi.reader.feature.bookdetail

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.IllustrationPreGenSettings
import com.mozhi.reader.core.illustration.automation.PreGenPacing
import com.mozhi.reader.core.illustration.automation.PreGenStopReason
import com.mozhi.reader.ui.components.FrostedSurface
import com.mozhi.reader.ui.theme.moReadMetrics

/** Connects [BookIllustrationPreGenViewModel] with the card, sheet, and snackbar host. */
@Composable
internal fun BookIllustrationPreGenHost(
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    viewModel: BookIllustrationPreGenViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showSheet by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is BookPreGenEvent.ShowMessageRes -> {
                    val text = if (event.arg != null) context.getString(event.resId, event.arg)
                    else context.getString(event.resId)
                    snackbarHostState.showSnackbar(text)
                }
            }
        }
    }

    BookIllustrationPreGenCard(
        state = state,
        onOpenSheet = {
            viewModel.refreshDailyUsage()
            viewModel.refreshArtPresets()
            showSheet = true
        },
        onStop = viewModel::stopPreGen,
        onResume = viewModel::resumeAfterStop,
        onDismissNotice = viewModel::dismissStopNotice,
        modifier = modifier
    )

    if (showSheet) {
        BookIllustrationPreGenSheet(
            state = state,
            onDismiss = { showSheet = false },
            onSelectChapterCount = viewModel::setChapterCount,
            onSelectPacing = viewModel::setPacing,
            onSelectDailyLimit = viewModel::setDailyImageLimit,
            onToggleCircuitBreaker = viewModel::setCircuitBreakerEnabled,
            onSelectScheme = viewModel::selectImageScheme,
            onSelectDirectorPreset = viewModel::selectDirectorPreset,
            onSelectStylePreset = viewModel::selectStylePreset,
            onToggleRetryUnfinished = viewModel::setRetryUnfinishedEnabled,
            onStartPreGen = { startIdx, count ->
                viewModel.startPreGen(startIdx, count)
            },
            onStopPreGen = viewModel::stopPreGen
        )
    }
}

/**
 * Refined paper-ink entry card for per-book batch illustration pre-generation.
 * Automatically inherits the cover-extracted [MaterialTheme.colorScheme.primary] tint.
 */
@Composable
internal fun BookIllustrationPreGenCard(
    state: BookIllustrationPreGenUiState,
    onOpenSheet: () -> Unit,
    onStop: () -> Unit,
    onResume: () -> Unit,
    onDismissNotice: () -> Unit,
    modifier: Modifier = Modifier
) {
    val radius = moReadMetrics().radiusFor(22)
    val accent = MaterialTheme.colorScheme.primary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val onPrimaryContainer = MaterialTheme.colorScheme.onPrimaryContainer

    FrostedSurface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("book-pregen-card"),
        shape = RoundedCornerShape(radius),
        shadowElevation = 3.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenSheet)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.v13911_pregen_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (state.isRunning) {
                        RunningBadgePill()
                    } else if (state.totalChapters > 0) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = primaryContainer.copy(alpha = 0.72f)
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.v13911_pregen_progress_pill,
                                    state.illustratedChapterCount,
                                    state.totalChapters
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = onPrimaryContainer,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                if (state.isRunning) {
                    Surface(
                        onClick = onStop,
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.8f),
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.testTag("book-pregen-card-stop")
                    ) {
                        Text(
                            text = stringResource(R.string.v13911_pregen_stop),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                } else {
                    Button(
                        onClick = onOpenSheet,
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accent,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.testTag("book-pregen-card-start")
                    ) {
                        Text(
                            text = stringResource(R.string.v13911_pregen_configure_start),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
            }

            Text(
                text = buildPreGenCardSubtitle(state),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("book-pregen-card-subtitle")
            )

            if (state.isRunning) {
                val fraction = state.activeProgressFraction
                if (fraction != null) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        color = accent,
                        trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .testTag("book-pregen-card-progress")
                    )
                } else {
                    LinearProgressIndicator(
                        color = accent,
                        trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                        gapSize = 0.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .testTag("book-pregen-card-progress")
                    )
                }
            }

            if (!state.isRunning && state.stopReason != null) {
                StopReasonBanner(
                    reason = state.stopReason,
                    generatedToday = state.generatedToday,
                    dailyLimit = state.activeDailyLimit,
                    detail = state.stopError,
                    onResume = onResume,
                    onDismiss = onDismissNotice
                )
            }
        }
    }
}

@Composable
private fun RunningBadgePill() {
    val transition = rememberInfiniteTransition(label = "pregenPulse")
    val pulseAlpha by transition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pregenPulseAlpha"
    )
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .alpha(pulseAlpha)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = stringResource(R.string.v13911_pregen_running_pill),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun StopReasonBanner(
    reason: PreGenStopReason,
    generatedToday: Int,
    dailyLimit: Int,
    detail: String,
    onResume: () -> Unit,
    onDismiss: () -> Unit
) {
    val containerColor = if (reason == PreGenStopReason.STOPPED_BY_CIRCUIT_BREAKER) {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
    }
    val contentColor = if (reason == PreGenStopReason.STOPPED_BY_CIRCUIT_BREAKER) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }
    val message = when (reason) {
        PreGenStopReason.STOPPED_BY_DAILY_LIMIT -> stringResource(
            R.string.v13911_pregen_stop_daily_limit,
            generatedToday,
            dailyLimit.coerceAtLeast(generatedToday)
        )
        PreGenStopReason.STOPPED_BY_CIRCUIT_BREAKER -> stringResource(
            R.string.v13911_pregen_stop_circuit_breaker,
            detail.trim()
        )
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("book-pregen-stop-banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onResume,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.testTag("book-pregen-resume-btn")
            ) {
                Text(
                    text = stringResource(R.string.v13911_pregen_continue),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                    maxLines = 1
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.i18n_cleanup_close),
                    tint = contentColor.copy(alpha = 0.75f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun buildPreGenCardSubtitle(state: BookIllustrationPreGenUiState): String {
    val todayText = if (state.activeDailyLimit > 0) {
        stringResource(R.string.v13911_pregen_today_limited, state.generatedToday, state.activeDailyLimit)
    } else {
        stringResource(R.string.v13911_pregen_today_unlimited, state.generatedToday)
    }
    if (state.isRunning) {
        val activeIdx = state.activeChapterIndex
        return if (activeIdx != null) {
            val chapterLabel = stringResource(R.string.v13911_pregen_chapter_num, activeIdx + 1)
            stringResource(
                if (state.activeChapterIsDrawing) R.string.v13911_pregen_running_status
                else R.string.v13911_pregen_running_status_queued,
                chapterLabel,
                todayText,
                state.remainingChapters
            )
        } else {
            stringResource(R.string.v13911_pregen_running_status_plain, todayText, state.remainingChapters)
        }
    }
    val pacingShort = when (state.settings.pacing) {
        PreGenPacing.STEADY -> stringResource(R.string.v13911_pregen_pacing_steady_short)
        PreGenPacing.BALANCED -> stringResource(R.string.v13911_pregen_pacing_balanced_short)
        PreGenPacing.FAST -> stringResource(R.string.v13911_pregen_pacing_fast_short)
    }
    val limitShort = if (state.settings.dailyImageLimit > 0) {
        stringResource(R.string.v13911_pregen_limit_short_limited, state.settings.dailyImageLimit)
    } else {
        stringResource(R.string.v13911_pregen_limit_short_unlimited)
    }
    return if (state.settings.chapterCount == IllustrationPreGenSettings.REMAINING_BOOK) {
        stringResource(R.string.v13911_pregen_idle_summary_all, pacingShort, limitShort)
    } else {
        stringResource(
            R.string.v13911_pregen_idle_summary_count,
            state.settings.chapterCount,
            pacingShort,
            limitShort
        )
    }
}
