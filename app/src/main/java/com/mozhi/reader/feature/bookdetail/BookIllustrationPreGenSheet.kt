package com.mozhi.reader.feature.bookdetail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.mozhi.reader.core.illustration.automation.IllustrationPreGenSettings
import com.mozhi.reader.core.illustration.automation.PreGenPacing
import com.mozhi.reader.ui.components.MoReadBottomSheet
import com.mozhi.reader.ui.components.MoReadWheelOption
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookIllustrationPreGenSheet(
    state: BookIllustrationPreGenUiState,
    onDismiss: () -> Unit,
    onSelectChapterCount: (Int) -> Unit,
    onSelectPacing: (PreGenPacing) -> Unit,
    onSelectDailyLimit: (Int) -> Unit,
    onToggleCircuitBreaker: (Boolean) -> Unit,
    onStartPreGen: (startChapterIndex: Int, chapterCount: Int) -> Unit,
    onStopPreGen: () -> Unit,
    onSelectScheme: (String) -> Unit = {},
    onSelectDirectorPreset: (String?) -> Unit = {},
    onSelectStylePreset: (String?) -> Unit = {},
    onToggleRetryUnfinished: (Boolean) -> Unit = {}
) {
    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        BookIllustrationPreGenSheetContent(
            state = state,
            onDismiss = onDismiss,
            onSelectChapterCount = onSelectChapterCount,
            onSelectPacing = onSelectPacing,
            onSelectDailyLimit = onSelectDailyLimit,
            onToggleCircuitBreaker = onToggleCircuitBreaker,
            onStartPreGen = onStartPreGen,
            onStopPreGen = onStopPreGen,
            onSelectScheme = onSelectScheme,
            onSelectDirectorPreset = onSelectDirectorPreset,
            onSelectStylePreset = onSelectStylePreset,
            onToggleRetryUnfinished = onToggleRetryUnfinished
        )
    }
}

@Composable
internal fun BookIllustrationPreGenSheetContent(
    state: BookIllustrationPreGenUiState,
    onDismiss: () -> Unit,
    onSelectChapterCount: (Int) -> Unit,
    onSelectPacing: (PreGenPacing) -> Unit,
    onSelectDailyLimit: (Int) -> Unit,
    onToggleCircuitBreaker: (Boolean) -> Unit,
    onStartPreGen: (startChapterIndex: Int, chapterCount: Int) -> Unit,
    onStopPreGen: () -> Unit,
    onSelectScheme: (String) -> Unit = {},
    onSelectDirectorPreset: (String?) -> Unit = {},
    onSelectStylePreset: (String?) -> Unit = {},
    onToggleRetryUnfinished: (Boolean) -> Unit = {}
) {
    var startMode by remember { mutableStateOf(PreGenStartMode.CURRENT) }
    var customStartIndex by remember(state.currentChapterIndex) { mutableIntStateOf(state.currentChapterIndex) }
    var showStartModeDialog by remember { mutableStateOf(false) }
    var showCustomStartWheel by remember { mutableStateOf(false) }
    var showCountWheel by remember { mutableStateOf(false) }
    var showSchemeWheel by remember { mutableStateOf(false) }
    var showDirectorWheel by remember { mutableStateOf(false) }
    var showStyleWheel by remember { mutableStateOf(false) }
    var showPacingDialog by remember { mutableStateOf(false) }
    var showDailyLimitWheel by remember { mutableStateOf(false) }

    val startIndex = when (startMode) {
        PreGenStartMode.CURRENT -> state.currentChapterIndex
        PreGenStartMode.FIRST -> 0
        PreGenStartMode.CUSTOM -> customStartIndex
    }.coerceIn(0, (state.totalChapters - 1).coerceAtLeast(0))
    val endIndex = state.rangeEndChapterIndex(startIndex, state.settings.chapterCount)
    val queueCount = state.resolvedChapterCount(startIndex, state.settings.chapterCount)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 18.dp)
            .testTag("book-pregen-sheet")
    ) {
        // 1. Header
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.v13911_pregen_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val posLabel = if (state.currentChapterTitle.isNotBlank()) {
                    stringResource(
                        R.string.v13911_pregen_reading_pos,
                        state.currentChapterIndex + 1,
                        state.currentChapterTitle.trim()
                    )
                } else {
                    stringResource(R.string.v13911_pregen_reading_pos_plain, state.currentChapterIndex + 1)
                }
                Text(
                    text = posLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onDismiss, modifier = Modifier.testTag("book-pregen-sheet-close")) {
                Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.i18n_cleanup_close))
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 2. Range group card
            GroupSectionLabel(stringResource(R.string.v13911_pregen_section_range))
            PaperGroupCard {
                val startValueText = when (startMode) {
                    PreGenStartMode.CURRENT -> stringResource(R.string.v13911_pregen_start_current, state.currentChapterIndex + 1)
                    PreGenStartMode.FIRST -> stringResource(R.string.v13911_pregen_start_first)
                    PreGenStartMode.CUSTOM -> stringResource(R.string.v13911_pregen_start_custom, customStartIndex + 1)
                }
                SheetSettingRow(
                    title = stringResource(R.string.v13911_pregen_start_chapter_title),
                    value = startValueText,
                    testTag = "book-pregen-start-row",
                    onClick = { showStartModeDialog = true }
                )
                GroupDivider()
                val countValueText = if (state.settings.chapterCount == IllustrationPreGenSettings.REMAINING_BOOK) {
                    stringResource(R.string.v13911_pregen_count_all)
                } else {
                    stringResource(R.string.v13911_pregen_count_value, state.settings.chapterCount)
                }
                SheetSettingRow(
                    title = stringResource(R.string.v13911_pregen_count_title),
                    value = countValueText,
                    testTag = "book-pregen-count-row",
                    onClick = { showCountWheel = true }
                )
                if (state.totalChapters > 0 && queueCount > 0) {
                    GroupDivider()
                    Text(
                        text = stringResource(R.string.v13911_pregen_range_preview, startIndex + 1, endIndex + 1),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("book-pregen-range-preview")
                    )
                }
            }

            // 2.5. Generation config group card (image scheme + director/ST preset)
            GroupSectionLabel(stringResource(R.string.v13911_pregen_section_config))
            PaperGroupCard {
                val schemeValue = when {
                    state.activeSchemeName.isBlank() -> stringResource(R.string.v13911_pregen_scheme_unset)
                    state.rotationEnabled && state.rotationSchemeCount >= 2 -> stringResource(
                        R.string.v13911_pregen_scheme_with_rotation,
                        state.activeSchemeName,
                        state.rotationSchemeCount
                    )
                    else -> state.activeSchemeName
                }
                SheetSettingRow(
                    title = stringResource(R.string.v13911_pregen_scheme_title),
                    value = schemeValue,
                    testTag = "book-pregen-scheme-row",
                    onClick = { if (state.availableSchemes.isNotEmpty()) showSchemeWheel = true }
                )
                GroupDivider()
                val directorValue = state.activeStPresetName.ifBlank {
                    stringResource(R.string.v13911_pregen_director_builtin)
                }
                SheetSettingRow(
                    title = stringResource(R.string.v13911_pregen_director_title),
                    value = directorValue,
                    testTag = "book-pregen-director-row",
                    onClick = { showDirectorWheel = true }
                )
                GroupDivider()
                val styleValue = resolvePreGenStyleDisplayName(state.activeStyleId, state.activeStyleName)
                    .ifBlank { stringResource(R.string.v13911_pregen_style_none) }
                SheetSettingRow(
                    title = stringResource(R.string.v13911_pregen_style_title),
                    value = styleValue,
                    testTag = "book-pregen-style-row",
                    onClick = { showStyleWheel = true }
                )
            }

            // 3. Pacing & guardrails group card (zero low-battery protection)
            GroupSectionLabel(stringResource(R.string.v13911_pregen_section_pacing))
            PaperGroupCard {
                val pacingValueText = when (state.settings.pacing) {
                    PreGenPacing.STEADY -> stringResource(R.string.v13911_pregen_pacing_steady_label)
                    PreGenPacing.BALANCED -> stringResource(R.string.v13911_pregen_pacing_balanced_label)
                    PreGenPacing.FAST -> stringResource(R.string.v13911_pregen_pacing_fast_label)
                }
                SheetSettingRow(
                    title = stringResource(R.string.v13911_pregen_pacing_title),
                    value = pacingValueText,
                    testTag = "book-pregen-pacing-row",
                    onClick = { showPacingDialog = true }
                )
                GroupDivider()
                val dailySub = if (state.settings.dailyImageLimit > 0) {
                    stringResource(R.string.v13911_pregen_daily_limit_sub, state.generatedToday, state.settings.dailyImageLimit)
                } else {
                    stringResource(R.string.v13911_pregen_daily_limit_sub_unlimited, state.generatedToday)
                }
                val dailyValue = if (state.settings.dailyImageLimit > 0) {
                    stringResource(R.string.v13911_pregen_daily_limit_value, state.settings.dailyImageLimit)
                } else {
                    stringResource(R.string.v13911_pregen_daily_limit_unlimited)
                }
                SheetSettingRow(
                    title = stringResource(R.string.v13911_pregen_daily_limit_title),
                    subtitle = dailySub,
                    value = dailyValue,
                    testTag = "book-pregen-daily-limit-row",
                    onClick = { showDailyLimitWheel = true }
                )
                GroupDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.v13911_pregen_circuit_title),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.v13911_pregen_circuit_desc),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = state.settings.circuitBreakerEnabled,
                        onCheckedChange = onToggleCircuitBreaker,
                        modifier = Modifier.testTag("book-pregen-circuit-switch")
                    )
                }
                GroupDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.v13911_pregen_retry_unfinished_title),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.v13911_pregen_retry_unfinished_desc),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = state.settings.retryUnfinishedEnabled,
                        onCheckedChange = onToggleRetryUnfinished,
                        modifier = Modifier.testTag("book-pregen-retry-unfinished-switch")
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // 4. Sticky bottom bar
        if (state.isRunning) {
            RunningStickyFooter(state = state, onStop = onStopPreGen)
        } else {
            val ctaText = if (queueCount > 0) {
                stringResource(R.string.v13911_pregen_cta_start, queueCount)
            } else {
                stringResource(R.string.v13911_pregen_cta_start_plain)
            }
            Button(
                onClick = { onStartPreGen(startIndex, state.settings.chapterCount) },
                enabled = !state.isSubmitting && queueCount > 0,
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(vertical = 14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("book-pregen-sheet-cta")
            ) {
                Text(
                    text = ctaText,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }

    if (showStartModeDialog) {
        StartChapterModeDialog(
            currentChapterNumber = state.currentChapterIndex + 1,
            selected = startMode,
            onDismiss = { showStartModeDialog = false },
            onSelect = { mode ->
                showStartModeDialog = false
                if (mode == PreGenStartMode.CUSTOM) showCustomStartWheel = true else startMode = mode
            }
        )
    }

    if (showCustomStartWheel && state.totalChapters > 0) {
        val options = (0 until state.totalChapters).map { idx ->
            MoReadWheelOption(
                idx,
                stringResource(R.string.v13911_pregen_chapter_num, idx + 1),
                state.chapterTitles[idx]?.takeIf(String::isNotBlank)
            )
        }
        MoReadWheelPickerSheet(
            title = stringResource(R.string.v13911_pregen_custom_wheel_title),
            options = options,
            selectedValue = customStartIndex.coerceIn(0, state.totalChapters - 1),
            onDismiss = { showCustomStartWheel = false },
            onConfirm = { picked ->
                showCustomStartWheel = false
                customStartIndex = picked
                startMode = PreGenStartMode.CUSTOM
            }
        )
    }

    if (showCountWheel) {
        val remaining = (state.totalChapters - startIndex).coerceAtLeast(1)
        val options = IllustrationPreGenSettings.CHAPTER_COUNT_OPTIONS.map { opt ->
            if (opt == IllustrationPreGenSettings.REMAINING_BOOK) {
                MoReadWheelOption(
                    opt,
                    stringResource(R.string.v13911_pregen_count_all),
                    stringResource(R.string.v13911_pregen_count_all_desc, remaining)
                )
            } else {
                MoReadWheelOption(
                    opt,
                    stringResource(R.string.v13911_pregen_count_value, opt),
                    stringResource(R.string.v13911_pregen_count_desc, opt)
                )
            }
        }
        MoReadWheelPickerSheet(
            title = stringResource(R.string.v13911_pregen_count_picker_title),
            options = options,
            selectedValue = state.settings.chapterCount,
            onDismiss = { showCountWheel = false },
            onConfirm = { picked ->
                showCountWheel = false
                onSelectChapterCount(picked)
            }
        )
    }

    if (showSchemeWheel && state.availableSchemes.isNotEmpty()) {
        PreGenSchemeWheelPicker(
            schemes = state.availableSchemes,
            activeSchemeId = state.activeSchemeId,
            rotationEnabled = state.rotationEnabled,
            rotationCount = state.rotationSchemeCount,
            onDismiss = { showSchemeWheel = false },
            onConfirm = { pickedId ->
                showSchemeWheel = false
                onSelectScheme(pickedId)
            }
        )
    }

    if (showDirectorWheel) {
        PreGenDirectorWheelPicker(
            presets = state.availableStPresets,
            activePresetId = state.activeStPresetId,
            onDismiss = { showDirectorWheel = false },
            onConfirm = { pickedId -> showDirectorWheel = false; onSelectDirectorPreset(pickedId) }
        )
    }
    if (showStyleWheel) {
        PreGenStyleWheelPicker(
            styles = state.availableStyles,
            activeStyleId = state.activeStyleId,
            onDismiss = { showStyleWheel = false },
            onConfirm = { pickedId -> showStyleWheel = false; onSelectStylePreset(pickedId) }
        )
    }

    if (showPacingDialog) {
        PacingPickerDialog(
            selected = state.settings.pacing,
            onDismiss = { showPacingDialog = false },
            onSelect = { picked ->
                showPacingDialog = false
                onSelectPacing(picked)
            }
        )
    }

    if (showDailyLimitWheel) {
        val options = IllustrationPreGenSettings.DAILY_LIMIT_OPTIONS.map { opt ->
            if (opt == 0) {
                MoReadWheelOption(
                    0,
                    stringResource(R.string.v13911_pregen_daily_limit_unlimited),
                    stringResource(R.string.v13911_pregen_daily_limit_unlimited_desc)
                )
            } else {
                MoReadWheelOption(
                    opt,
                    stringResource(R.string.v13911_pregen_daily_limit_value, opt),
                    stringResource(R.string.v13911_pregen_daily_limit_opt_desc)
                )
            }
        }
        MoReadWheelPickerSheet(
            title = stringResource(R.string.v13911_pregen_daily_limit_picker_title),
            options = options,
            selectedValue = state.settings.dailyImageLimit,
            onDismiss = { showDailyLimitWheel = false },
            onConfirm = { picked ->
                showDailyLimitWheel = false
                onSelectDailyLimit(picked)
            }
        )
    }
}
