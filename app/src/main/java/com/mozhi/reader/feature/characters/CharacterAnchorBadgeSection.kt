package com.mozhi.reader.feature.characters

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.CharacterAnchorResolver
import com.mozhi.reader.ai.media.CharacterAnchorStore
import java.io.File

internal data class ResolvedAnchorBinding(
    val anchorPath: String?,
    val onLockAnchor: ((String) -> Unit)?,
    val onClearAnchor: (() -> Unit)?,
    val onGenerateAnchor: (() -> Unit)? = null,
    val generatorController: CharacterAnchorGenerationController? = null,
    val onCommitted: ((key: String, name: String, path: String) -> Unit)? = null
)

internal fun loadValidAnchorPaths(context: Context, bookId: Long): Map<String, String> =
    CharacterAnchorStore.forContext(context).validAnchorsForBook(bookId).mapValues { it.value.imagePath }

internal fun applyAnchorsToCards(
    cards: List<UnifiedCharacterCard>,
    anchorPaths: Map<String, String>
): List<UnifiedCharacterCard> = cards.map { card ->
    card.copy(visualAnchorPath = if (card.isNarrator) null else anchorPaths[card.characterKey])
}

internal fun persistCardVisualAnchor(
    context: Context,
    bookId: Long,
    characterKey: String,
    imagePath: String,
    characterName: String,
    sourceLabel: String
): Result<String> {
    if (!CharacterAnchorResolver.isUsableImageFile(imagePath)) {
        return Result.failure(IllegalArgumentException(context.getString(R.string.v141_anchor_notice_file_missing)))
    }
    return runCatching {
        CharacterAnchorStore.forContext(context).setAnchor(
            bookId = bookId,
            characterKey = characterKey,
            imagePath = imagePath,
            characterName = characterName,
            sourceLabel = sourceLabel
        )
        val displayName = characterName.trim().ifBlank { characterKey }
        context.getString(R.string.v141_anchor_notice_locked, displayName)
    }
}

internal fun clearCardVisualAnchor(
    context: Context,
    bookId: Long,
    characterKey: String,
    characterName: String
): String {
    CharacterAnchorStore.forContext(context).clearAnchor(bookId, characterKey)
    val displayName = characterName.trim()
    return if (displayName.isNotEmpty()) {
        context.getString(R.string.v141_anchor_notice_cleared, displayName)
    } else {
        context.getString(R.string.v141_anchor_notice_cleared_generic)
    }
}

/**
 * Resolves live visual anchor state & callbacks for [UnifiedCharacterDetailSheet].
 * Automatically binds to the enclosing Hilt [UnifiedCharacterHubViewModel] when callers
 * don't pass explicit callbacks, keeping unrelated feature screens untouched.
 */
@Composable
internal fun rememberLiveAnchorBinding(
    card: UnifiedCharacterCard?,
    explicitAnchorPath: String?,
    explicitOnLock: ((String) -> Unit)?,
    explicitOnClear: (() -> Unit)?
): ResolvedAnchorBinding {
    val autoBind = remember(card?.characterKey, card?.isNarrator, explicitAnchorPath, explicitOnLock, explicitOnClear) {
        explicitAnchorPath == null && explicitOnLock == null && explicitOnClear == null &&
            card != null && !card.isNarrator
    }
    val owner = LocalViewModelStoreOwner.current
    val hasHiltOwner = !LocalInspectionMode.current &&
        owner is HasDefaultViewModelProviderFactory &&
        owner.defaultViewModelProviderFactory.javaClass.name.contains("HiltViewModelFactory")
    val hubVm: UnifiedCharacterHubViewModel? = if (autoBind && hasHiltOwner) {
        hiltViewModel<UnifiedCharacterHubViewModel>()
    } else null
    val hubState = hubVm?.state?.collectAsStateWithLifecycle()?.value
    val livePath = when {
        explicitAnchorPath != null -> explicitAnchorPath
        card != null && hubState != null -> hubState.cards.firstOrNull { it.characterKey == card.characterKey }?.visualAnchorPath
            ?: card.visualAnchorPath
        else -> card?.visualAnchorPath
    }
    val liveLock = explicitOnLock ?: if (hubVm != null && card != null) {
        { path: String -> hubVm.lockVisualAnchor(card.characterKey, path, card.name, sourceLabel = "card") }
    } else null
    val liveClear = explicitOnClear ?: if (hubVm != null && card != null) {
        { hubVm.clearVisualAnchor(card.characterKey, card.name) }
    } else null
    val liveGenerate = if (hubVm != null && card != null && !card.isNarrator) {
        { hubVm.openAnchorGenerator(card) }
    } else null
    val liveCommitted: ((String, String, String) -> Unit)? = if (hubVm != null) {
        { key, name, path -> hubVm.onAnchorPortraitCommitted(key, name, path) }
    } else null
    return ResolvedAnchorBinding(livePath, liveLock, liveClear, liveGenerate, hubVm?.anchorGenerator, liveCommitted)
}

@Composable
internal fun CharacterAnchorGeneratorDialogHost(
    binding: ResolvedAnchorBinding,
    card: UnifiedCharacterCard?
) {
    val controller = binding.generatorController ?: return
    val genState = controller.state.collectAsStateWithLifecycle().value
    if (!genState.visible || (card != null && genState.characterKey != card.characterKey)) return
    CharacterAnchorGeneratorDialog(
        state = genState,
        onSelectFraming = controller::selectFraming,
        onStartGeneration = controller::startGeneration,
        onCancelGeneration = controller::cancelGeneration,
        onSelectCandidate = controller::selectCandidate,
        onConfirmSelection = {
            controller.confirmSelection { dest ->
                binding.onCommitted?.invoke(genState.characterKey, genState.characterName, dest.absolutePath)
            }
        },
        onDismiss = controller::dismiss
    )
}

/**
 * Compact paper-ink face-lock anchor strip rendered inside the character detail identity section.
 * Shows current locked anchor thumbnail + status badge, with one-tap Lock / Replace / Clear actions.
 */
@Composable
internal fun CharacterAnchorBadgeStrip(
    anchorPath: String?,
    candidatePath: String?,
    enabled: Boolean,
    onLock: ((String) -> Unit)?,
    onClear: (() -> Unit)?,
    onPreviewImage: (String) -> Unit,
    modifier: Modifier = Modifier,
    onGenerate: (() -> Unit)? = null
) {
    val cleanAnchor = anchorPath?.takeIf(String::isNotBlank)
    val anchorFile = remember(cleanAnchor) { cleanAnchor?.let(::File) }
    val hasValidAnchorFile = anchorFile != null && anchorFile.isFile
    val isLocked = cleanAnchor != null && hasValidAnchorFile
    val anchorMissing = cleanAnchor != null && !hasValidAnchorFile
    val cleanCandidate = candidatePath?.takeIf(String::isNotBlank)
    val candidateSameAsAnchor = cleanAnchor != null && cleanCandidate != null &&
        CharacterAnchorStore.normalizePath(cleanAnchor) == CharacterAnchorStore.normalizePath(cleanCandidate)
    val thumbFile = remember(cleanAnchor, cleanCandidate, hasValidAnchorFile) {
        if (hasValidAnchorFile) anchorFile else cleanCandidate?.let(::File)?.takeIf(File::isFile)
    }

    val containerColor = if (isLocked) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val borderColor = if (isLocked) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.40f)
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        border = BorderStroke(if (isLocked) 1.dp else 0.5.dp, borderColor),
        modifier = modifier.fillMaxWidth().testTag("unified-anchor-strip")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(7.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                modifier = Modifier
                    .size(width = 34.dp, height = 42.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .clickable(enabled = thumbFile != null) { thumbFile?.absolutePath?.let(onPreviewImage) }
            ) {
                if (thumbFile != null) {
                    AsyncImage(
                        model = thumbFile,
                        contentDescription = stringResource(R.string.v141_anchor_thumb_cd),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.CenterFocusStrong,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (isLocked) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            modifier = Modifier.testTag("unified-anchor-locked-badge")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PushPin,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = stringResource(R.string.v141_anchor_badge_locked),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1
                                )
                            }
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.v141_anchor_section_title),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                    }
                }
                Text(
                    text = when {
                        isLocked -> stringResource(R.string.v141_anchor_status_locked_desc)
                        anchorMissing -> stringResource(R.string.v141_anchor_status_missing_desc)
                        cleanCandidate != null -> stringResource(R.string.v141_anchor_status_unlocked_desc)
                        else -> stringResource(R.string.v141_anchor_status_empty_desc)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (anchorMissing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isLocked) {
                    Text(
                        text = stringResource(R.string.v141_anchor_status_locked_nsfw_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (isLocked) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (onClear != null) {
                        TextButton(
                            onClick = onClear,
                            enabled = enabled,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(26.dp).testTag("unified-anchor-clear-btn")
                        ) {
                            Icon(Icons.Outlined.LockOpen, null, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = stringResource(R.string.v141_anchor_action_clear),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                    }
                    if (!candidateSameAsAnchor && cleanCandidate != null && onLock != null) {
                        TextButton(
                            onClick = { onLock(cleanCandidate) },
                            enabled = enabled,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(24.dp).testTag("unified-anchor-replace-btn")
                        ) {
                            Text(
                                text = stringResource(R.string.v141_anchor_action_replace_current),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                    }
                }
            } else if (cleanCandidate != null && onLock != null) {
                OutlinedButton(
                    onClick = { onLock(cleanCandidate) },
                    enabled = enabled,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.height(30.dp).testTag("unified-anchor-lock-btn")
                ) {
                    Icon(Icons.Outlined.PushPin, null, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = stringResource(R.string.v141_anchor_action_lock_default),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1
                    )
                }
            }
        }
        if (onGenerate != null) {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f)
            )
            TextButton(
                onClick = onGenerate,
                enabled = enabled,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                modifier = Modifier.fillMaxWidth().height(32.dp).testTag("unified-anchor-generate-btn")
            ) {
                Icon(Icons.Outlined.AutoAwesome, null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(5.dp))
                Text(
                    text = stringResource(
                        if (isLocked) R.string.v142_anchor_action_regenerate
                        else R.string.v142_anchor_action_generate
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
        }
    }
}
