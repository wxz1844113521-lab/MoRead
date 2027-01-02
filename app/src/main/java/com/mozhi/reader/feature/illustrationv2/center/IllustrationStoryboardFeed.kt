package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.feature.illustrationv2.IllustrationShotUi

data class StoryboardCharacterPill(
    val key: String,
    val name: String,
    val appearanceZh: String = "",
    val tagsEn: String = "",
    val outfit: String = "",
    val locked: Boolean = false
)

enum class StoryboardPrimaryActionKind { PLAN_CHAPTER, REPLAN_CHAPTER, GENERATE_ALL, PAUSE, ADOPT_ALL }

data class StoryboardPrimaryAction(
    val kind: StoryboardPrimaryActionKind,
    val count: Int = 0
)

/**
 * Single-page vertical storyboard card feed replacing the former 5-step top rail.
 * Combines compact toolbar, shared [IllustrationRecipeBar], tappable character capsules,
 * expandable shot cards ([StoryboardShotCard]), and a dynamic bottom CTA bar.
 */
@Composable
fun IllustrationStoryboardFeed(
    recipe: IllustrationRecipeBarState,
    characters: List<StoryboardCharacterPill>,
    shots: List<IllustrationShotUi>,
    running: Boolean,
    primaryAction: StoryboardPrimaryAction,
    modifier: Modifier = Modifier,
    errorBanner: String? = null,
    onSelectPassages: () -> Unit = {},
    onPlanChapter: () -> Unit = {},
    onClearDrafts: () -> Unit = {},
    onClickCharacter: (StoryboardCharacterPill) -> Unit = {},
    onClickRecipeMode: () -> Unit = {},
    onClickRecipeStyle: () -> Unit = {},
    onClickRecipeScheme: () -> Unit = {},
    onClickRecipeCharacters: () -> Unit = {},
    onOpenShotDetail: (String) -> Unit = {},
    onGenerateShot: (String) -> Unit = {},
    onRedrawShot: (String) -> Unit = {},
    onAdoptShot: (String, String, Int) -> Unit = { _, _, _ -> },
    onSelectCandidate: (String, String, Int) -> Unit = { _, _, _ -> },
    onRetryShot: (String) -> Unit = {},
    onPrimaryAction: () -> Unit = {},
    onSaveInlinePrompt: (String, String) -> Unit = { _, _ -> },
    onDeleteShot: (String) -> Unit = {},
    liveHeader: (@Composable () -> Unit)? = null,
    planning: Boolean = false,
    chapterLoading: Boolean = false,
    embedded: Boolean = false
) {
    Column(modifier = modifier.fillMaxSize().testTag("studio-storyboard-feed")) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onSelectPassages,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 36.dp).testTag("studio-tool-select")
            ) {
                Icon(Icons.Outlined.Add, null, Modifier.size(16.dp))
                Text(stringResource(R.string.v139_studio_tool_select), Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(
                onClick = onPlanChapter,
                enabled = !planning && !chapterLoading && !running,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 36.dp).testTag("studio-tool-chapter")
            ) {
                Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(16.dp))
                Text(stringResource(R.string.v139_studio_tool_chapter), Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelMedium)
            }
            Box(Modifier.weight(1f))
            TextButton(
                onClick = onClearDrafts,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.testTag("studio-tool-clear")
            ) {
                Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(16.dp))
                Text(stringResource(R.string.v139_studio_tool_clear), Modifier.padding(start = 2.dp), style = MaterialTheme.typography.labelMedium)
            }
        }

        IllustrationRecipeBar(
            state = recipe,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            onClickMode = onClickRecipeMode,
            onClickStyle = onClickRecipeStyle,
            onClickScheme = onClickRecipeScheme,
            onClickCharacters = onClickRecipeCharacters
        )

        if (characters.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.v139_studio_characters_row),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                characters.forEach { pill ->
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { onClickCharacter(pill) }
                            .testTag("studio-char-pill-${pill.key}")
                    ) {
                        Row(
                            Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(pill.name, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                            Icon(Icons.Outlined.Edit, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                Text(
                    stringResource(R.string.v139_studio_characters_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }
        }

        if (!errorBanner.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFFB53B2C).copy(alpha = 0.10f),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Text(errorBanner, style = MaterialTheme.typography.bodySmall, color = Color(0xFFB53B2C), modifier = Modifier.padding(10.dp))
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (liveHeader != null) {
                item(key = "live-task-header") { liveHeader() }
            }
            if (shots.isEmpty() && liveHeader == null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            Modifier.padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (planning) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(22.dp).testTag("studio-empty-planning-spinner")
                                )
                                Text(
                                    stringResource(R.string.v144_studio_empty_planning_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.testTag("studio-empty-planning-title")
                                )
                                Text(
                                    stringResource(R.string.v144_studio_empty_planning_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Text(stringResource(R.string.v139_studio_feed_empty_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(stringResource(R.string.v139_studio_feed_empty_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            } else {
                items(shots, key = { it.id }) { shot ->
                    StoryboardShotCard(
                        shot = shot,
                        busy = running,
                        onOpenDetail = { onOpenShotDetail(shot.id) },
                        onGenerate = { onGenerateShot(shot.id) },
                        onRedraw = { onRedrawShot(shot.id) },
                        onAdopt = { vId, idx -> onAdoptShot(shot.id, vId, idx) },
                        onSelectCandidate = { vId, idx -> onSelectCandidate(shot.id, vId, idx) },
                        onRetry = { onRetryShot(shot.id) },
                        onSaveInlinePrompt = { pos -> onSaveInlinePrompt(shot.id, pos) },
                        onDelete = { onDeleteShot(shot.id) }
                    )
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                Modifier.fillMaxWidth()
                    .then(if (!embedded) Modifier.navigationBarsPadding() else Modifier)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                val showSpinner = chapterLoading || planning
                val ctaLabel = when {
                    chapterLoading -> stringResource(R.string.v144_studio_cta_loading_chapter)
                    planning -> stringResource(R.string.v144_studio_cta_planning_chapter)
                    else -> when (primaryAction.kind) {
                        StoryboardPrimaryActionKind.PLAN_CHAPTER -> stringResource(R.string.v139_studio_cta_plan_chapter)
                        StoryboardPrimaryActionKind.REPLAN_CHAPTER -> stringResource(R.string.v139_studio_cta_replan_chapter)
                        StoryboardPrimaryActionKind.GENERATE_ALL -> stringResource(R.string.v139_studio_cta_generate_all, primaryAction.count)
                        StoryboardPrimaryActionKind.PAUSE -> stringResource(R.string.v139_studio_cta_pause)
                        StoryboardPrimaryActionKind.ADOPT_ALL -> stringResource(R.string.v139_studio_cta_adopt_all, primaryAction.count)
                    }
                }
                Button(
                    onClick = onPrimaryAction,
                    enabled = !showSpinner,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("studio-bottom-primary-cta")
                ) {
                    if (showSpinner) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f),
                            modifier = Modifier.padding(end = 8.dp).size(18.dp).testTag("studio-bottom-primary-spinner")
                        )
                    }
                    Text(ctaLabel, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
