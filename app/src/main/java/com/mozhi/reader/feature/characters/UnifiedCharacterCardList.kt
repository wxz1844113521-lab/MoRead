package com.mozhi.reader.feature.characters

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.core.characteranalysis.CharacterRole
import java.io.File

/** Minimalist paper-ink header: title + count on left, "+ New" and "More" menu on right. */
@Composable
fun UnifiedCharacterHeader(
    count: Int,
    pendingAnalysisCount: Int,
    lockableCount: Int,
    outfitCount: Int,
    busy: Boolean,
    onAddNew: () -> Unit,
    onExtractChapters: () -> Unit,
    onAutoFillVoices: () -> Unit,
    onImportPack: () -> Unit,
    onExportPack: () -> Unit,
    onOpenAnalysis: (() -> Unit)? = null,
    onOpenStoryLook: (() -> Unit)? = null,
    onLockAll: (() -> Unit)? = null,
    onOpenOutfits: (() -> Unit)? = null,
    onOpenEnginePolicy: (() -> Unit)? = null,
    showMoreRedDot: Boolean = false,
    modifier: Modifier = Modifier
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = modifier.fillMaxWidth().testTag("unified-char-header"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.sw_char_page_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.sw_char_count, count),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Spacer(Modifier.weight(1f))
        TextButton(
            onClick = onAddNew,
            enabled = !busy,
            modifier = Modifier.testTag("unified-char-add-btn")
        ) {
            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(3.dp))
            Text(stringResource(R.string.sw_char_action_new), style = MaterialTheme.typography.labelLarge)
        }
        Box {
            IconButton(
                onClick = { menuOpen = true },
                modifier = Modifier.testTag("unified-char-more-btn")
            ) {
                Box {
                    Icon(Icons.Outlined.MoreHoriz, contentDescription = stringResource(R.string.sw_char_action_more))
                    if (showMoreRedDot && pendingAnalysisCount > 0) {
                        Box(
                            Modifier
                                .size(7.dp)
                                .align(Alignment.TopEnd)
                                .offset(x = 2.dp, y = (-2).dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.error)
                        )
                    }
                }
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.sw_char_menu_extract_chapters)) },
                    enabled = !busy,
                    onClick = { menuOpen = false; onExtractChapters() }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.sw_char_menu_autofill_voices)) },
                    enabled = !busy,
                    onClick = { menuOpen = false; onAutoFillVoices() }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.sw_char_menu_import_pack)) },
                    enabled = !busy,
                    onClick = { menuOpen = false; onImportPack() }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.sw_char_menu_export_pack)) },
                    enabled = !busy && count > 0,
                    onClick = { menuOpen = false; onExportPack() }
                )
                if (onOpenAnalysis != null || onOpenStoryLook != null || onOpenOutfits != null || onLockAll != null || onOpenEnginePolicy != null) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                }
                if (onOpenAnalysis != null && pendingAnalysisCount > 0) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.sw_char_menu_analysis_count, pendingAnalysisCount)) },
                        onClick = { menuOpen = false; onOpenAnalysis() }
                    )
                }
                if (onOpenStoryLook != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.sw_char_menu_story_look)) },
                        onClick = { menuOpen = false; onOpenStoryLook() }
                    )
                }
                if (onLockAll != null && lockableCount > 0) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.sw_char_menu_lock_all, lockableCount)) },
                        enabled = !busy,
                        onClick = { menuOpen = false; onLockAll() }
                    )
                }
                if (onOpenOutfits != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.sw_char_menu_outfits, outfitCount)) },
                        onClick = { menuOpen = false; onOpenOutfits() }
                    )
                }
                if (onOpenEnginePolicy != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.sw_char_menu_engine_policy)) },
                        onClick = { menuOpen = false; onOpenEnginePolicy() }
                    )
                }
            }
        }
    }
}

/**
 * Compact paper-ink character row separated by a hairline ink rule (no heavy card shell):
 * - Left: compact 44dp rounded square avatar
 * - Middle: tight 2~3 lines (Name + light aliases + badge/lock, 1-line summary, voice + looks)
 * - Right: restrained in-place voice preview icon button
 */
@Composable
fun UnifiedCharacterCardRow(
    card: UnifiedCharacterCard,
    onClick: () -> Unit,
    onPreviewVoice: () -> Unit,
    modifier: Modifier = Modifier,
    onBindVoice: (() -> Unit)? = null
) {
    val permanentPreview = card.permanentAppearance.ifBlank { card.legacyAppearance }.trim()
    val outfitRaw = if (card.outfitCleared) "" else card.defaultOutfit.trim()
    val clearedBadge = if (card.outfitCleared) stringResource(R.string.sw_char_outfit_cleared_badge) else ""
    val summaryText = resolveReadableCharacterSummary(
        permanent = permanentPreview,
        outfit = outfitRaw,
        localizedSummary = card.localizedSummary,
        clearedBadge = clearedBadge
    ).ifBlank { stringResource(R.string.sw_char_no_appearance) }
    val hasAppearance = permanentPreview.isNotBlank() || card.defaultOutfit.isNotBlank() || card.outfitCleared
    val metaLine = buildList {
        add(card.voiceLabel)
        if (!card.isNarrator && card.wardrobeCount > 0) {
            add(stringResource(R.string.wc_card_wardrobe_count, card.wardrobeCount))
        }
        if (!card.isNarrator && card.looksCount > 0) {
            add(stringResource(R.string.sw_char_looks_count, card.looksCount))
        }
    }.joinToString(" · ")

    val isLightSurface = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val secondaryInk = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (isLightSurface) 0.90f else 0.82f)
    val aliasInk = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (isLightSurface) 0.72f else 0.66f)
    val placeholderInk = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (isLightSurface) 0.68f else 0.60f)
    val lockTint = MaterialTheme.colorScheme.primary.copy(alpha = if (isLightSurface) 0.88f else 0.82f)
    val previewIconTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (isLightSurface) 0.86f else 0.78f)
    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isLightSurface) 0.42f else 0.30f)
    val formattedAliases = remember(card.aliases) {
        card.aliases.split(',', '，', '、').map(String::trim).filter(String::isNotEmpty).joinToString("、")
    }
    Column(modifier = modifier.fillMaxWidth().testTag("unified-char-card-${card.characterKey}")) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 4.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CharacterSquareAvatar(name = card.name, imagePath = card.primaryImagePath)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = card.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (card.narrativeRole == CharacterRole.PROTAGONIST) {
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = if (isLightSurface) 0.90f else 0.82f)
                        ) {
                            Text(
                                text = stringResource(R.string.sw_char_badge_protagonist),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                    if (card.appearanceLocked) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = stringResource(R.string.sw_char_badge_locked),
                            tint = lockTint,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    if (!card.visualAnchorPath.isNullOrBlank()) {
                        Icon(
                            imageVector = Icons.Outlined.PushPin,
                            contentDescription = stringResource(R.string.v141_anchor_list_badge_cd),
                            tint = lockTint,
                            modifier = Modifier.size(13.dp).testTag("unified-char-anchor-badge-${card.characterKey}")
                        )
                    }
                    if (formattedAliases.isNotEmpty()) {
                        Text(
                            text = formattedAliases,
                            style = MaterialTheme.typography.labelSmall,
                            color = aliasInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = if (isLightSurface) 0.90f else 0.82f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = summaryText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (hasAppearance) secondaryInk else placeholderInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (card.isVoiceUnbound) {
                Surface(
                    onClick = onBindVoice ?: onClick,
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = if (isLightSurface) 0.85f else 0.72f),
                    border = BorderStroke(0.5.dp, dividerColor),
                    modifier = Modifier.testTag("unified-char-bind-voice-${card.characterKey}")
                ) {
                    Text(
                        text = stringResource(R.string.sw_char_bind_voice),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            } else {
                Surface(
                    onClick = onPreviewVoice,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(0.5.dp, dividerColor),
                    modifier = Modifier.size(34.dp).testTag("unified-char-preview-${card.characterKey}")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.VolumeUp,
                            contentDescription = stringResource(R.string.sw_char_preview_voice),
                            tint = previewIconTint,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
    }
}

@Composable
private fun CharacterSquareAvatar(name: String, imagePath: String?) {
    val file = remember(imagePath) { imagePath?.takeIf(String::isNotBlank)?.let(::File) }
    val hasValidFile = file != null && file.isFile
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f)),
        modifier = Modifier.size(44.dp)
    ) {
        if (hasValidFile) {
            AsyncImage(
                model = file,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = name.trim().firstOrNull()?.toString() ?: "?",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
