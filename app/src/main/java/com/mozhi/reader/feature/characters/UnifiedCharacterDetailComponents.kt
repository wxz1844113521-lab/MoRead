package com.mozhi.reader.feature.characters

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.illustration.vision.CharacterCardMeta
import java.io.File

internal const val GENDER_VALUE_UNSPECIFIED = 0
internal const val GENDER_VALUE_FEMALE = 1
internal const val GENDER_VALUE_MALE = 2

internal fun genderCodeToInt(code: String): Int = when (code) {
    CharacterCardMeta.GENDER_FEMALE -> GENDER_VALUE_FEMALE
    CharacterCardMeta.GENDER_MALE -> GENDER_VALUE_MALE
    else -> GENDER_VALUE_UNSPECIFIED
}

internal fun genderIntToCode(value: Int): String = when (value) {
    GENDER_VALUE_FEMALE -> CharacterCardMeta.GENDER_FEMALE
    GENDER_VALUE_MALE -> CharacterCardMeta.GENDER_MALE
    else -> CharacterCardMeta.GENDER_UNSPECIFIED
}

@Composable
internal fun PaperInkCard(
    title: String,
    showDivider: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.90f),
                    modifier = Modifier.weight(1f)
                )
                trailing?.invoke()
            }
            content()
        }
        if (showDivider) {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ReferenceSlotRow(
    refIds: List<String>,
    gallery: List<IllustrationEntity>,
    enabled: Boolean,
    onAddClick: () -> Unit,
    onPromote: (Int) -> Unit,
    onView: (String) -> Unit,
    onRemove: (Int) -> Unit
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (slotIndex in 0 until CharacterCardMeta.MAX_REFERENCE_IMAGES) {
            val token = refIds.getOrNull(slotIndex)
            val resolvedPath = token?.let { resolveReferenceImagePath(it, gallery) }
            val file = resolvedPath?.let(::File)?.takeIf(File::isFile)
            var slotMenu by remember(slotIndex, token) { mutableStateOf(false) }
            Box(Modifier.weight(1f).aspectRatio(1.18f)) {
                if (token != null && file != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            if (slotIndex == 0) 1.5.dp else 1.dp,
                            if (slotIndex == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                        ),
                        modifier = Modifier
                            .fillMaxSize()
                            .combinedClickable(
                                enabled = enabled,
                                onClick = { onView(file.absolutePath) },
                                onLongClick = { slotMenu = true }
                            )
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            AsyncImage(model = file, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            if (slotIndex == 0) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = Color.Black.copy(alpha = 0.58f),
                                    modifier = Modifier.align(Alignment.TopStart).padding(5.dp)
                                ) {
                                    Text(
                                        stringResource(R.string.sw_detail_ref_primary),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                    }
                    DropdownMenu(expanded = slotMenu, onDismissRequest = { slotMenu = false }) {
                        if (slotIndex > 0) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.sw_detail_ref_set_primary)) },
                                onClick = { slotMenu = false; onPromote(slotIndex) }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.sw_detail_ref_view_large)) },
                            onClick = { slotMenu = false; onView(file.absolutePath) }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.sw_detail_ref_remove), color = MaterialTheme.colorScheme.error) },
                            onClick = { slotMenu = false; onRemove(slotIndex) }
                        )
                    }
                } else {
                    Surface(
                        onClick = onAddClick,
                        enabled = enabled && refIds.size < CharacterCardMeta.MAX_REFERENCE_IMAGES,
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxSize().testTag("unified-ref-slot-$slotIndex")
                    ) {
                        Column(
                            Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Outlined.AddPhotoAlternate, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(19.dp))
                            Spacer(Modifier.size(2.dp))
                            Text(stringResource(R.string.sw_detail_ref_add), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ReferenceSourceChoiceDialog(
    onFromGallery: () -> Unit,
    onFromAlbum: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sw_detail_ref_pick_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    onClick = onFromGallery,
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.sw_detail_ref_from_gallery), modifier = Modifier.padding(14.dp))
                }
                Surface(
                    onClick = onFromAlbum,
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.sw_detail_ref_from_album), modifier = Modifier.padding(14.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.sw_action_cancel)) }
        }
    )
}

@Composable
internal fun CollapsibleLookTimelineSection(
    timeline: List<com.mozhi.reader.core.illustration.vision.LookTimelinePoint>,
    chapterTitles: Map<Int, String>,
    expanded: Boolean,
    busy: Boolean,
    canAddLook: Boolean,
    onToggle: () -> Unit,
    onAddLook: (() -> Unit)?,
    onDeleteLook: ((String) -> Unit)?
) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable { onToggle() }
            .padding(vertical = 4.dp)
            .testTag("unified-detail-timeline-toggle"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.sw_detail_timeline_entry, timeline.size),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Icon(
            if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
    AnimatedVisibility(visible = expanded) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (timeline.isEmpty()) {
                Text(
                    stringResource(R.string.sw_detail_timeline_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                timeline.forEach { point ->
                    val chLabel = chapterTitles[point.sinceChapter]?.takeIf(String::isNotBlank)
                        ?: "Ch.${point.sinceChapter + 1}"
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "$chLabel · ${point.natural}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (onDeleteLook != null) {
                            IconButton(onClick = { onDeleteLook(point.id) }, modifier = Modifier.size(28.dp)) {
                                Icon(
                                    Icons.Outlined.DeleteOutline,
                                    stringResource(R.string.sw_action_confirm_delete),
                                    Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
            if (onAddLook != null && canAddLook) {
                TextButton(onClick = onAddLook, enabled = !busy) {
                    Text(stringResource(R.string.sw_detail_timeline_add), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
