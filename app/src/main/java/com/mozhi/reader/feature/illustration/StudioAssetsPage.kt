package com.mozhi.reader.feature.illustration

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.StudioLexiconEntryEntity
import com.mozhi.reader.core.database.entity.StudioMacroRuleEntity
import com.mozhi.reader.core.database.entity.StudioLexiconPackEntity
import com.mozhi.reader.core.database.entity.StudioMaterialEntity
import com.mozhi.reader.core.database.entity.StudioPromptChannelEntity
import com.mozhi.reader.core.media.MaterialMacros
import com.mozhi.reader.core.media.MaterialParts
import com.mozhi.reader.core.media.ArchiveMergeStrategy
import com.mozhi.reader.core.media.MaterialArchiveExtractor
import com.mozhi.reader.core.media.PromptChannel
import com.mozhi.reader.ui.components.MoReadButton
import com.mozhi.reader.ui.components.MoReadButtonStyle
import com.mozhi.reader.ui.components.MoReadPill
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.MoReadSwitchRow
import com.mozhi.reader.ui.components.MoReadTextField
import com.mozhi.reader.ui.components.asString
import com.mozhi.reader.ui.theme.MoReadSpacing
import com.mozhi.reader.ui.theme.fieldContainerColor
import com.mozhi.reader.ui.theme.moReadMetrics
import java.io.File
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

private val materialCategories = listOf("ALL", "CHARACTER", "SCENE", "PROP", "STYLE", "OTHER")
private val lexiconCategories = listOf("GENERAL", "CHARACTER", "ARTIST", "COPYRIGHT", "META", "CUSTOM")
private const val MATERIAL_REFERENCE_LIMIT = 6

internal fun LazyListScope.materialsPage(
    state: StudioState,
    actions: StudioActions,
    showBookArchiveExtract: Boolean = state.bookId > 0L,
    showHubChips: Boolean = true,
    isGlobalWorkshop: Boolean = state.bookId <= 0L,
    onCopyPrompt: ((StudioMaterialEntity) -> Unit)? = null
) {
    val visible = StudioWorkbench.materials(state.materials, state.materialQuery, state.materialCategory)
    item("material-controls") {
        Column(verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
            MoReadTextField(
                value = state.materialQuery,
                onValueChange = actions.materialQuery,
                modifier = Modifier.testTag("material-search"),
                leadingIcon = Icons.Outlined.Search,
                placeholder = stringResource(R.string.image_studio_material_search)
            )
            MaterialCategoryFilters(state.materialCategory, actions.materialCategory)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)
            ) {
                MoReadButton(
                    text = stringResource(R.string.image_studio_material_new),
                    onClick = actions.newMaterial,
                    modifier = Modifier.weight(1f).testTag("material-new"),
                    style = MoReadButtonStyle.Tonal,
                    icon = Icons.Outlined.Add
                )
                if (showBookArchiveExtract) {
                    MoReadButton(
                        text = stringResource(R.string.image_studio_material_extract_archives),
                        onClick = actions.extractArchives,
                        modifier = Modifier.weight(1f).testTag("material-extract-archives"),
                        style = MoReadButtonStyle.Outlined,
                        enabled = !state.busy && !state.loading
                    )
                }
            }
            if (state.archiveCandidates.isNotEmpty()) {
                ArchiveCandidateSection(state, actions)
            }
            if (showHubChips) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(MoReadSpacing.xs)
                ) {
                    FilterChip(
                        selected = false,
                        onClick = actions.openMacroRules,
                        label = { Text(stringResource(R.string.image_studio_macro_rules), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.testTag("open-macro-rules")
                    )
                    FilterChip(
                        selected = false,
                        onClick = actions.openPromptChannels,
                        label = { Text(stringResource(R.string.image_studio_channels), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.testTag("open-prompt-channels")
                    )
                    FilterChip(
                        selected = false,
                        onClick = actions.openCustomLexicon,
                        label = { Text(stringResource(R.string.image_studio_custom_lexicon), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.testTag("open-custom-lexicon")
                    )
                }
            }
        }
    }
    state.materialNotice?.let { notice ->
        item("material-notice") {
            AssetNotice(notice.asString(), actions.clearMaterialNotice)
        }
    }
    when {
        state.materials.isEmpty() -> item("material-empty") {
            MoReadSection {
                Text(
                    stringResource(R.string.image_studio_material_empty),
                    Modifier.padding(MoReadSpacing.l),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        visible.isEmpty() -> item("material-no-match") {
            MoReadSection {
                Text(
                    stringResource(R.string.image_studio_material_no_match),
                    Modifier.padding(MoReadSpacing.l),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        else -> items(visible, key = { it.id }) { material ->
            MaterialCard(
                material = material,
                state = state,
                actions = actions,
                isGlobalWorkshop = isGlobalWorkshop,
                onCopyPrompt = onCopyPrompt
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArchiveCandidateSection(state: StudioState, actions: StudioActions) {
    MoReadSection(modifier = Modifier.testTag("material-archive-candidates")) {
        Column(
            Modifier.padding(horizontal = MoReadSpacing.l, vertical = MoReadSpacing.m),
            verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.image_studio_material_archive_candidates),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                TextButton(
                    onClick = actions.clearArchiveCandidates,
                    modifier = Modifier.testTag("material-archive-clear")
                ) {
                    Text(stringResource(R.string.image_studio_material_archive_clear))
                }
            }
            Text(
                stringResource(R.string.image_studio_material_archive_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            state.archiveCandidates.forEach { archive ->
                ArchiveCandidateCard(archive, state, actions)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArchiveCandidateCard(
    archive: MaterialArchiveExtractor.Archive,
    state: StudioState,
    actions: StudioActions
) {
    Column(
        Modifier
            .fillMaxWidth()
            .testTag("material-archive-${archive.kind}-${archive.name}")
            .background(fieldContainerColor(), MaterialTheme.shapes.medium)
            .padding(MoReadSpacing.m),
        verticalArrangement = Arrangement.spacedBy(MoReadSpacing.xs)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                archive.name,
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            MoReadPill(
                stringResource(
                    if (archive.kind == MaterialParts.KIND_CHARACTER)
                        R.string.image_studio_material_kind_character
                    else R.string.image_studio_material_kind_outfit
                )
            )
        }
        if (archive.aliases.isNotEmpty()) {
            Text(
                stringResource(
                    R.string.image_studio_material_archive_aliases,
                    archive.aliases.joinToString("、")
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
            Text(
                stringResource(R.string.image_studio_material_archive_parts, archive.parts.size),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (archive.boundOutfits.isNotEmpty()) {
                Text(
                    archive.boundOutfits.joinToString("、"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s),
            verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)
        ) {
            MoReadButton(
                stringResource(R.string.image_studio_material_archive_new),
                { actions.mergeArchive(archive, ArchiveMergeStrategy.IMPORT_NEW) },
                Modifier.testTag("material-archive-new-${archive.name}"),
                style = MoReadButtonStyle.Tonal,
                enabled = !state.busy
            )
            MoReadButton(
                stringResource(R.string.image_studio_material_archive_overwrite),
                { actions.mergeArchive(archive, ArchiveMergeStrategy.OVERWRITE) },
                Modifier.testTag("material-archive-overwrite-${archive.name}"),
                style = MoReadButtonStyle.Outlined,
                enabled = !state.busy
            )
            MoReadButton(
                stringResource(R.string.image_studio_material_archive_fill),
                { actions.mergeArchive(archive, ArchiveMergeStrategy.FILL_EMPTY) },
                Modifier.testTag("material-archive-fill-${archive.name}"),
                style = MoReadButtonStyle.Outlined,
                enabled = !state.busy
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MaterialCategoryFilters(selected: String, onSelect: (String) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s),
        verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)
    ) {
        materialCategories.forEach { category ->
            val active = category == selected
            val shape = CircleShape
            Text(
                text = materialCategoryLabel(category),
                style = MaterialTheme.typography.labelLarge,
                color = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clip(shape)
                    .background(
                        if (active) MaterialTheme.colorScheme.primaryContainer
                        else fieldContainerColor()
                    )
                    .then(
                        if (active) Modifier.border(
                            1.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = .32f),
                            shape
                        ) else Modifier
                    )
                    .clickable { onSelect(category) }
                    .padding(horizontal = MoReadSpacing.m, vertical = MoReadSpacing.s)
                    .testTag("material-category-$category")
            )
        }
    }
}

@Composable
private fun MaterialCard(
    material: StudioMaterialEntity,
    state: StudioState,
    actions: StudioActions,
    isGlobalWorkshop: Boolean = false,
    onCopyPrompt: ((StudioMaterialEntity) -> Unit)? = null
) {
    var confirmingDelete by remember(material.id) { mutableStateOf(false) }
    val referenceIds = remember(material.referenceIds) {
        StudioWorkbench.materialReferenceIds(material.referenceIds)
    }
    val firstImage = remember(referenceIds, state.assets) {
        referenceIds.firstNotNullOfOrNull { id -> state.assets.firstOrNull { it.id == id } }
    }
    val summary = material.positive.ifBlank {
        material.notes.ifBlank { material.negative }
    }
    MoReadSection(
        modifier = Modifier
            .testTag("material-card-${material.id}")
            .clickable { actions.editMaterial(material) }
    ) {
        Column(
            Modifier.padding(horizontal = MoReadSpacing.m, vertical = MoReadSpacing.s + 2.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AssetThumbnail(
                    path = firstImage?.filePath,
                    fallback = material.name.take(1),
                    modifier = Modifier.size(44.dp)
                )
                Spacer(Modifier.size(MoReadSpacing.s + 2.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        material.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MoReadPill(materialKindLabel(material))
                        MoReadPill(
                            stringResource(
                                if (material.bookId == null) R.string.image_studio_material_scope_all
                                else R.string.image_studio_material_scope_book
                            )
                        )
                    }
                }
                IconButton(
                    onClick = { actions.toggleMaterialFavorite(material) },
                    modifier = Modifier.size(34.dp).testTag("material-favorite-${material.id}")
                ) {
                    Icon(
                        if (material.favorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        stringResource(
                            if (material.favorite) R.string.image_studio_material_unfavorite
                            else R.string.image_studio_material_favorite
                        ),
                        modifier = Modifier.size(18.dp),
                        tint = if (material.favorite) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = { actions.editMaterial(material) },
                    modifier = Modifier.size(34.dp).testTag("material-edit-${material.id}")
                ) {
                    Icon(
                        Icons.Outlined.Edit,
                        stringResource(R.string.image_studio_edit),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = { confirmingDelete = true },
                    modifier = Modifier.size(34.dp).testTag("material-delete-${material.id}")
                ) {
                    Icon(
                        Icons.Outlined.Delete,
                        stringResource(R.string.image_studio_delete),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
            if (summary.isNotBlank()) {
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)
            ) {
                Text(
                    buildString {
                        append(stringResource(R.string.image_studio_material_uses, material.useCount))
                        append(" · ")
                        append(stringResource(R.string.image_studio_material_reference_count, referenceIds.size))
                        if (material.tags.isNotBlank()) {
                            append(" · #")
                            append(material.tags.take(24))
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isGlobalWorkshop && onCopyPrompt != null) {
                    TextButton(
                        onClick = { onCopyPrompt(material) },
                        modifier = Modifier.testTag("material-copy-${material.id}"),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                    ) {
                        Text(
                            stringResource(R.string.drawing_workshop_copy_prompt),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                } else {
                    TextButton(
                        onClick = { actions.applyMaterial(material) },
                        modifier = Modifier.testTag("material-apply-${material.id}"),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                    ) {
                        Text(
                            stringResource(R.string.image_studio_material_use),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }
    }
    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = {
                Text(stringResource(R.string.image_studio_material_delete_title, material.name))
            },
            text = { Text(stringResource(R.string.image_studio_material_delete_hint)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmingDelete = false
                    actions.deleteMaterial(material)
                }) {
                    Text(
                        stringResource(R.string.image_studio_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) {
                    Text(stringResource(R.string.image_studio_close))
                }
            }
        )
    }
}

internal fun LazyListScope.materialEditorPage(state: StudioState, actions: StudioActions) {
    val material = state.materialDraft ?: return
    val existing = state.materials.any { it.id == material.id }
    item("material-editor") {
        MaterialEditor(material, state, actions, existing)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MaterialEditor(
    material: StudioMaterialEntity,
    state: StudioState,
    actions: StudioActions,
    existing: Boolean
) {
    var confirmingDelete by remember(material.id) { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let(actions.importMaterialImage)
    }
    val referenceIds = remember(material.referenceIds) {
        StudioWorkbench.materialReferenceIds(material.referenceIds)
    }
    val assets = remember(state.assets) { state.assets.associateBy { it.id } }
    Column(verticalArrangement = Arrangement.spacedBy(MoReadSpacing.l)) {
        MoReadSection {
            Column(
                Modifier.padding(MoReadSpacing.l),
                verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)
            ) {
                MoReadTextField(
                    material.name,
                    { actions.materialDraft(material.copy(name = it)) },
                    Modifier.testTag("material-name"),
                    label = stringResource(R.string.image_studio_material_name),
                    placeholder = stringResource(R.string.image_studio_material_name_hint)
                )
                Text(
                    stringResource(R.string.image_studio_material_category),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s),
                    verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)
                ) {
                    materialCategories.filterNot { it == "ALL" }.forEach { category ->
                        val active = category == material.category
                        Text(
                            materialCategoryLabel(category),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (active) MaterialTheme.colorScheme.primaryContainer
                                    else fieldContainerColor()
                                )
                                .clickable {
                                    actions.materialDraft(material.copy(category = category))
                                }
                                .padding(horizontal = MoReadSpacing.m, vertical = MoReadSpacing.s)
                                .testTag("material-editor-category-$category")
                        )
                    }
                }
                Text(
                    stringResource(R.string.image_studio_material_scope),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                    ScopePill(
                        text = stringResource(R.string.image_studio_material_scope_book),
                        selected = material.bookId != null,
                        modifier = Modifier.weight(1f)
                    ) {
                        actions.materialDraft(
                            material.copy(bookId = material.bookId ?: state.bookId)
                        )
                    }
                    ScopePill(
                        text = stringResource(R.string.image_studio_material_scope_all),
                        selected = material.bookId == null,
                        modifier = Modifier.weight(1f)
                    ) {
                        actions.materialDraft(material.copy(bookId = null))
                    }
                }
                Text(
                    stringResource(R.string.image_studio_material_kind),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s),
                    verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)
                ) {
                    val kindChoices: List<Pair<String, Int>> = listOf(
                        MaterialParts.KIND_CHARACTER to R.string.image_studio_material_kind_character,
                        MaterialParts.KIND_OUTFIT to R.string.image_studio_material_kind_outfit,
                        "OTHER" to R.string.image_studio_material_kind_plain
                    )
                    kindChoices.forEach { (kind, label) ->
                        val active = material.kind == kind
                        Text(
                            stringResource(label),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (active) MaterialTheme.colorScheme.primaryContainer
                                    else fieldContainerColor()
                                )
                                .clickable {
                                    actions.materialDraft(material.copy(kind = kind,
                                        category = if (kind == MaterialParts.KIND_CHARACTER) "CHARACTER"
                                        else if (kind == MaterialParts.KIND_OUTFIT) "STYLE" else material.category))
                                }
                                .padding(horizontal = MoReadSpacing.m, vertical = MoReadSpacing.s)
                                .testTag("material-editor-kind-$kind")
                        )
                    }
                }
            }
        }
        if (MaterialParts.isLayeredKind(material.kind)) {
            MaterialPartsEditor(material, actions)
        }
        MoReadSection(title = stringResource(R.string.image_studio_material_editor_edit)) {
            Column(
                Modifier.padding(MoReadSpacing.l),
                verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)
            ) {
                MoReadTextField(
                    material.positive,
                    { actions.materialDraft(material.copy(positive = it)) },
                    Modifier.testTag("material-positive"),
                    label = stringResource(R.string.image_studio_prompt),
                    singleLine = false,
                    minLines = 4
                )
                MoReadTextField(
                    material.negative,
                    { actions.materialDraft(material.copy(negative = it)) },
                    Modifier.testTag("material-negative"),
                    label = stringResource(R.string.image_studio_negative),
                    singleLine = false,
                    minLines = 2
                )
                MoReadTextField(
                    material.tags,
                    { actions.materialDraft(material.copy(tags = it)) },
                    Modifier.testTag("material-tags"),
                    label = stringResource(R.string.image_studio_material_tags),
                    placeholder = stringResource(R.string.image_studio_material_tags_hint)
                )
                MoReadTextField(
                    material.notes,
                    { actions.materialDraft(material.copy(notes = it)) },
                    Modifier.testTag("material-notes"),
                    label = stringResource(R.string.image_studio_material_notes),
                    placeholder = stringResource(R.string.image_studio_material_notes_hint),
                    singleLine = false,
                    minLines = 2
                )
            }
        }
        MoReadSection(
            title = stringResource(R.string.image_studio_material_references),
            footer = stringResource(R.string.image_studio_material_reference_hint)
        ) {
            Column(
                Modifier.padding(MoReadSpacing.l),
                verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s),
                    verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)
                ) {
                    referenceIds.forEach { id ->
                        val asset = assets[id]
                        Box(
                            Modifier
                                .size(92.dp)
                                .clip(moReadMetrics().cardShape)
                                .background(fieldContainerColor())
                        ) {
                            AssetThumbnail(
                                path = asset?.filePath,
                                fallback = "?",
                                modifier = Modifier.fillMaxSize(),
                                rounded = false
                            )
                            IconButton(
                                onClick = { actions.removeMaterialImage(id) },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(2.dp)
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = .84f))
                            ) {
                                Icon(
                                    Icons.Outlined.Close,
                                    stringResource(R.string.image_studio_remove),
                                    Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                    if (referenceIds.size < MATERIAL_REFERENCE_LIMIT) {
                        Box(
                            Modifier
                                .size(92.dp)
                                .clip(moReadMetrics().cardShape)
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant,
                                    moReadMetrics().cardShape
                                )
                                .clickable { picker.launch("image/*") }
                                .testTag("material-add-reference"),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    Icons.Outlined.Add,
                                    stringResource(R.string.image_studio_material_add_reference)
                                )
                                Text(
                                    stringResource(R.string.image_studio_material_add_reference),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
        if (existing) {
            MoReadSection {
                MoReadButton(
                    stringResource(R.string.image_studio_delete),
                    { confirmingDelete = true },
                    Modifier
                        .fillMaxWidth()
                        .padding(MoReadSpacing.l)
                        .testTag("material-editor-delete"),
                    style = MoReadButtonStyle.Outlined,
                    icon = Icons.Outlined.Delete,
                    colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                )
            }
        }
    }
    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = {
                Text(stringResource(R.string.image_studio_material_delete_title, material.name))
            },
            text = { Text(stringResource(R.string.image_studio_material_delete_hint)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmingDelete = false
                    actions.deleteMaterial(material)
                }) {
                    Text(
                        stringResource(R.string.image_studio_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) {
                    Text(stringResource(R.string.image_studio_close))
                }
            }
        )
    }
}

/**
 * 分层素材编辑器：按身体 / 服装部位分组，每个部位用 `通用|[状态]标签` 语法填写。
 * 这里只改草稿文本，宏展开与合并仍在 [MaterialParts] 里完成，界面不做第二套解析。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MaterialPartsEditor(material: StudioMaterialEntity, actions: StudioActions) {
    val kind = material.kind
    val parts = remember(material.partsJson) { MaterialParts.decodeParts(material.partsJson) }
    val states = MaterialParts.statesFor(kind)
    val stateLabels = MaterialParts.stateLabelsFor(kind)
    var expanded by remember(material.id, kind) { mutableStateOf(setOf(MaterialParts.groupsFor(kind).first().id)) }
    val macroMaterial = remember(material.name, material.aliases, material.trigger, parts, kind) {
        com.mozhi.reader.core.media.MacroMaterial(
            id = material.id,
            kind = kind,
            name = material.name,
            aliases = material.aliases.split(',', '，', '|', '｜').map(String::trim).filter(String::isNotEmpty),
            description = material.description,
            trigger = material.trigger,
            parts = parts
        )
    }
    val tokens = remember(macroMaterial) { MaterialMacros.tokenSummary(macroMaterial) }
    val previewState = if (kind == MaterialParts.KIND_OUTFIT) "intact" else "covered"
    val previewRule = MaterialMacros.defaultRules(kind).firstOrNull { it.name == "upper" }
    val preview = remember(parts, previewRule, kind) {
        MaterialParts.joinPartsForState(kind, parts, previewState, previewRule?.targetParts)
    }
    fun updatePart(key: String, value: String) {
        val next = parts.toMutableMap()
        if (value.isBlank()) next.remove(key) else next[key] = value
        actions.materialDraft(material.copy(partsJson = MaterialParts.encodeParts(next)))
    }
    MoReadSection(
        title = stringResource(R.string.image_studio_material_parts),
        footer = stringResource(R.string.image_studio_material_parts_hint),
        modifier = Modifier.testTag("material-parts")
    ) {
        Column(Modifier.padding(MoReadSpacing.l), verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
            Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                MoReadPill(stringResource(R.string.image_studio_material_token_total, tokens["total"] ?: 0))
                MoReadPill(stringResource(R.string.image_studio_material_token_upper, tokens["upper"] ?: 0))
                MoReadPill(stringResource(R.string.image_studio_material_token_full, tokens["full"] ?: 0))
            }
            states.forEach { state ->
                Text(
                    stringResource(R.string.image_studio_material_state_line, state,
                        stateLabels[state].orEmpty()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            MaterialParts.groupsFor(kind).forEach { group ->
                val open = group.id in expanded
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            expanded = if (open) expanded - group.id else expanded + group.id
                        }
                        .padding(vertical = MoReadSpacing.xs)
                        .testTag("material-group-${group.id}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (open) Icons.Outlined.Close else Icons.Outlined.Add,
                        null,
                        Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        group.label,
                        Modifier.weight(1f).padding(start = MoReadSpacing.s),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        stringResource(R.string.image_studio_material_group_filled,
                            group.keys.count { parts[it].orEmpty().isNotBlank() }, group.keys.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (open) {
                    group.keys.forEach { key ->
                        val def = MaterialParts.partsFor(kind).firstOrNull { it.key == key } ?: return@forEach
                        MoReadTextField(
                            value = parts[key].orEmpty(),
                            onValueChange = { updatePart(key, it) },
                            modifier = Modifier.testTag("material-part-$key"),
                            label = def.label,
                            placeholder = def.placeholder,
                            supporting = def.hint,
                            singleLine = false,
                            minLines = 2
                        )
                    }
                }
            }
            MoReadTextField(
                material.trigger,
                { actions.materialDraft(material.copy(trigger = it)) },
                Modifier.testTag("material-trigger"),
                label = stringResource(R.string.image_studio_material_trigger),
                supporting = stringResource(R.string.image_studio_material_trigger_hint),
                singleLine = false,
                minLines = 2
            )
            MoReadTextField(
                material.aliases,
                { actions.materialDraft(material.copy(aliases = it)) },
                Modifier.testTag("material-aliases"),
                label = stringResource(R.string.image_studio_material_aliases),
                supporting = stringResource(R.string.image_studio_material_aliases_hint)
            )
            MoReadTextField(
                material.description,
                { actions.materialDraft(material.copy(description = it)) },
                Modifier.testTag("material-description"),
                label = stringResource(R.string.image_studio_material_description),
                singleLine = false,
                minLines = 2
            )
            Text(
                stringResource(R.string.image_studio_material_preview, previewState),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                preview.ifBlank { stringResource(R.string.image_studio_material_preview_empty) },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun ScopePill(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
        else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .clip(CircleShape)
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer
                else fieldContainerColor()
            )
            .clickable(onClick = onClick)
            .padding(horizontal = MoReadSpacing.m, vertical = MoReadSpacing.m),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun AssetThumbnail(
    path: String?,
    fallback: String,
    modifier: Modifier = Modifier,
    rounded: Boolean = true
) {
    val shape = if (rounded) moReadMetrics().cardShape else androidx.compose.foundation.shape.RoundedCornerShape(0.dp)
    Box(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center
    ) {
        Text(fallback, style = MaterialTheme.typography.titleMedium)
        if (!path.isNullOrBlank()) {
            AsyncImage(
                File(path),
                null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
    }
}

internal fun LazyListScope.lexiconPage(
    state: StudioState,
    actions: StudioActions,
    showCustomButton: Boolean = true
) {
    val needle = state.lexiconQuery.trim()
    val visible = state.lexiconPacks.filter { pack ->
        needle.isBlank() ||
            pack.name.contains(needle, ignoreCase = true) ||
            pack.sourceName.contains(needle, ignoreCase = true) ||
            pack.category.contains(needle, ignoreCase = true)
    }
    item("lexicon-overview") {
        val tags = state.lexiconPacks.sumOf { it.entryCount }
        val enabled = state.lexiconPacks.count { it.enabled }
        MoReadSection(title = stringResource(R.string.image_studio_lexicon_overview)) {
            Column(
                Modifier.padding(MoReadSpacing.l).testTag("lexicon-overview"),
                verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
                    LexiconStat(
                        stringResource(R.string.image_studio_lexicon_stat_packs),
                        state.lexiconPacks.size.toString(),
                        Modifier.weight(1f)
                    )
                    LexiconStat(
                        stringResource(R.string.image_studio_lexicon_stat_tags),
                        tags.toString(),
                        Modifier.weight(1f)
                    )
                    LexiconStat(
                        stringResource(R.string.image_studio_lexicon_stat_enabled),
                        enabled.toString(),
                        Modifier.weight(1f)
                    )
                }
                if (showCustomButton) {
                    MoReadButton(
                        stringResource(
                            R.string.image_studio_lexicon_custom_open,
                            state.customEntries.size
                        ),
                        actions.openCustomLexicon,
                        Modifier.testTag("lexicon-open-custom"),
                        style = MoReadButtonStyle.Outlined,
                        icon = Icons.Outlined.Edit
                    )
                }
            }
        }
    }
    item("lexicon-controls") {
        Column(verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
            Text(
                stringResource(R.string.image_studio_lexicon_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            MoReadTextField(
                state.lexiconQuery,
                actions.lexiconQuery,
                Modifier.testTag("lexicon-search"),
                leadingIcon = Icons.Outlined.Search,
                placeholder = stringResource(R.string.image_studio_lexicon_search)
            )
            LexiconImportButton(actions)
            MoReadButton(
                text = if (state.lexiconInstalling.isBlank())
                    stringResource(R.string.image_studio_lexicon_builtin_install)
                else stringResource(R.string.image_studio_lexicon_builtin_installing, state.lexiconInstalling),
                onClick = actions.installBuiltinLexicons,
                modifier = Modifier.testTag("lexicon-install-builtin"),
                style = MoReadButtonStyle.Tonal,
                icon = Icons.Outlined.UploadFile,
                enabled = !state.busy && state.lexiconInstalling.isBlank()
            )
            Text(
                stringResource(R.string.image_studio_lexicon_builtin_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    state.lexiconNotice?.let { notice ->
        item("lexicon-notice") {
            AssetNotice(notice.asString(), actions.clearLexiconNotice)
        }
    }
    when {
        state.lexiconPacks.isEmpty() -> item("lexicon-empty") {
            MoReadSection {
                Text(
                    stringResource(R.string.image_studio_lexicon_empty),
                    Modifier.padding(MoReadSpacing.l),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        visible.isEmpty() -> item("lexicon-no-match") {
            MoReadSection {
                Text(
                    stringResource(R.string.image_studio_lexicon_no_match),
                    Modifier.padding(MoReadSpacing.l),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        else -> items(visible, key = { it.id }) { pack ->
            LexiconPackCard(pack, actions)
        }
    }
}

@Composable
private fun LexiconStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun LexiconImportButton(actions: StudioActions) {
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) actions.importLexicons(uris)
    }
    MoReadButton(
        stringResource(R.string.image_studio_lexicon_import),
        { picker.launch(arrayOf("*/*")) },
        Modifier.testTag("lexicon-import"),
        style = MoReadButtonStyle.Tonal,
        icon = Icons.Outlined.UploadFile
    )
    Text(
        stringResource(R.string.image_studio_lexicon_import_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun LexiconPackCard(pack: StudioLexiconPackEntity, actions: StudioActions) {
    var confirmingDelete by remember(pack.id) { mutableStateOf(false) }
    MoReadSection(modifier = Modifier.testTag("lexicon-pack-${pack.id}")) {
        MoReadSwitchRow(
            title = pack.name,
            checked = pack.enabled,
            onCheckedChange = { actions.toggleLexiconPack(pack) },
            subtitle = buildString {
                append(lexiconCategoryLabel(pack.category))
                append(" · ")
                append(stringResource(R.string.image_studio_lexicon_count, pack.entryCount))
                if (pack.sourceName.isNotBlank()) {
                    append('\n')
                    append(stringResource(R.string.image_studio_lexicon_source, pack.sourceName))
                }
            }
        )
        Row(
            Modifier.padding(
                start = MoReadSpacing.l,
                end = MoReadSpacing.l,
                bottom = MoReadSpacing.s
            )
        ) {
            Text(
                stringResource(R.string.image_studio_lexicon_installed),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(
                onClick = { confirmingDelete = true },
                modifier = Modifier.testTag("lexicon-delete-${pack.id}")
            ) {
                Text(
                    stringResource(R.string.image_studio_lexicon_uninstall),
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = {
                Text(stringResource(R.string.image_studio_lexicon_delete_title, pack.name))
            },
            text = { Text(stringResource(R.string.image_studio_lexicon_delete_hint)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmingDelete = false
                    actions.deleteLexiconPack(pack)
                }) {
                    Text(
                        stringResource(R.string.image_studio_lexicon_uninstall),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) {
                    Text(stringResource(R.string.image_studio_close))
                }
            }
        )
    }
}

/* ============================== 素材宏规则 ============================== */

internal fun LazyListScope.macroRulesPage(state: StudioState, actions: StudioActions) {
    val draft = state.macroDraft
    if (draft != null) {
        item("macro-editor") { MacroEditor(draft, state, actions) }
        return
    }
    val needle = state.macroQuery.trim()
    val visible = state.macroRules.filter { rule ->
        needle.isBlank() || rule.name.contains(needle, ignoreCase = true) ||
            rule.description.contains(needle, ignoreCase = true)
    }
    item("macro-controls") {
        Column(verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
            Text(
                stringResource(R.string.image_studio_macro_rules_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            MoReadTextField(
                state.macroQuery, actions.macroQuery, Modifier.testTag("macro-search"),
                leadingIcon = Icons.Outlined.Search,
                placeholder = stringResource(R.string.image_studio_macro_search)
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s),
                verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)
            ) {
                MoReadButton(stringResource(R.string.image_studio_macro_new), { actions.editMacroRule(null) },
                    Modifier.testTag("macro-new"), style = MoReadButtonStyle.Tonal, icon = Icons.Outlined.Add)
                MoReadButton(stringResource(R.string.image_studio_macro_restore), actions.restoreDefaultMacros,
                    Modifier.testTag("macro-restore"), style = MoReadButtonStyle.Outlined)
            }
        }
    }
    state.libraryNotice?.let { notice ->
        item("macro-notice") { AssetNotice(notice.asString(), actions.clearLibraryNotice) }
    }
    if (state.macroRules.isEmpty()) {
        item("macro-empty") {
            MoReadSection {
                Text(stringResource(R.string.image_studio_macro_empty),
                    Modifier.padding(MoReadSpacing.l),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }
    if (visible.isEmpty()) {
        item("macro-no-match") {
            MoReadSection {
                Text(stringResource(R.string.image_studio_macro_no_match),
                    Modifier.padding(MoReadSpacing.l),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }
    items(visible, key = { it.id }) { rule -> MacroRuleCard(rule, actions) }
}

@Composable
private fun MacroRuleCard(rule: StudioMacroRuleEntity, actions: StudioActions) {
    var confirmingDelete by remember(rule.id) { mutableStateOf(false) }
    val parts = remember(rule.targetPartsJson) {
        runCatching {
            com.mozhi.reader.ai.media.ImageRecipeCodec.json.decodeFromString(
                ListSerializer(String.serializer()),
                rule.targetPartsJson
            )
        }.getOrDefault(emptyList())
    }
    MoReadSection(modifier = Modifier.testTag("macro-card-${rule.id}")) {
        Column(Modifier.padding(MoReadSpacing.l), verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.image_studio_macro_token_sample, rule.name), Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                MoReadPill(stringResource(if (rule.kind == MaterialParts.KIND_OUTFIT)
                    R.string.image_studio_macro_kind_outfit else R.string.image_studio_macro_kind_character))
                if (rule.builtin) MoReadPill(stringResource(R.string.image_studio_macro_builtin))
            }
            if (rule.description.isNotBlank()) {
                Text(rule.description, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                stringResource(R.string.image_studio_macro_parts_count, parts.size,
                    parts.joinToString(", ") { MaterialParts.partLabel(rule.kind, it) }),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
                TextButton(onClick = { actions.editMacroRule(rule) },
                    modifier = Modifier.testTag("macro-edit-${rule.id}")) {
                    Text(stringResource(R.string.image_studio_edit))
                }
                TextButton(onClick = { confirmingDelete = true },
                    modifier = Modifier.testTag("macro-delete-${rule.id}")) {
                    Text(stringResource(R.string.image_studio_delete), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text(stringResource(R.string.image_studio_macro_delete_title, rule.name)) },
            text = { Text(stringResource(R.string.image_studio_macro_delete_hint)) },
            confirmButton = {
                TextButton(onClick = { confirmingDelete = false; actions.deleteMacroRule(rule) }) {
                    Text(stringResource(R.string.image_studio_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) {
                    Text(stringResource(R.string.image_studio_close))
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MacroEditor(rule: StudioMacroRuleEntity, state: StudioState, actions: StudioActions) {
    val selected = remember(rule.targetPartsJson) {
        runCatching {
            com.mozhi.reader.ai.media.ImageRecipeCodec.json.decodeFromString(
                ListSerializer(String.serializer()),
                rule.targetPartsJson
            )
        }.getOrDefault(emptyList())
    }
    Column(verticalArrangement = Arrangement.spacedBy(MoReadSpacing.l)) {
        MoReadSection {
            Column(Modifier.padding(MoReadSpacing.l), verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
                MoReadTextField(rule.name, { actions.macroDraft(rule.copy(name = it)) },
                    Modifier.testTag("macro-name"),
                    label = stringResource(R.string.image_studio_macro_name),
                    supporting = stringResource(R.string.image_studio_macro_name_hint))
                MoReadTextField(rule.description, { actions.macroDraft(rule.copy(description = it)) },
                    Modifier.testTag("macro-description"),
                    label = stringResource(R.string.image_studio_macro_description),
                    singleLine = false, minLines = 2)
                Text(stringResource(R.string.image_studio_macro_kind),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                    val kindChoices: List<Pair<String, Int>> =
                        listOf(MaterialParts.KIND_CHARACTER to R.string.image_studio_macro_kind_character,
                            MaterialParts.KIND_OUTFIT to R.string.image_studio_macro_kind_outfit)
                    kindChoices.forEach { (kind, label) ->
                        val active = rule.kind == kind
                        Text(
                            stringResource(label),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f).clip(CircleShape)
                                .background(if (active) MaterialTheme.colorScheme.primaryContainer
                                else fieldContainerColor())
                                .clickable {
                                    actions.macroDraft(rule.copy(kind = kind,
                                        targetPartsJson = com.mozhi.reader.ai.media.ImageRecipeCodec.json.encodeToString(
                                            ListSerializer(String.serializer()), emptyList<String>()
                                        )))
                                }
                                .padding(vertical = MoReadSpacing.m),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }
        }
        MoReadSection(title = stringResource(R.string.image_studio_macro_parts),
            footer = stringResource(R.string.image_studio_macro_parts_hint)) {
            Column(Modifier.padding(MoReadSpacing.l), verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
                MaterialParts.groupsFor(rule.kind).forEach { group ->
                    Text(group.label, style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s),
                        verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                        group.keys.forEach { key ->
                            val active = key in selected
                            Text(
                                MaterialParts.partLabel(rule.kind, key),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.clip(CircleShape)
                                    .background(if (active) MaterialTheme.colorScheme.primaryContainer
                                    else fieldContainerColor())
                                    .clickable { actions.toggleMacroDraftPart(key) }
                                    .padding(horizontal = MoReadSpacing.m, vertical = MoReadSpacing.s)
                                    .testTag("macro-part-$key")
                            )
                        }
                    }
                }
            }
        }
        MoReadSection {
            Text(
                stringResource(
                    R.string.image_studio_macro_preview,
                    stringResource(
                        R.string.image_studio_macro_token_preview,
                        rule.name.ifBlank { stringResource(R.string.image_studio_macro_token_fallback) },
                        MaterialParts.statesFor(rule.kind).first()
                    )
                ),
                Modifier.padding(MoReadSpacing.l),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/* ============================== 提示词通道 ============================== */

internal fun LazyListScope.promptChannelsPage(state: StudioState, actions: StudioActions) {
    val draft = state.channelDraft
    if (draft != null) {
        item("channel-editor") { ChannelEditor(draft, actions) }
        return
    }
    val needle = state.channelQuery.trim()
    val visible = state.promptChannels.filter { channel ->
        needle.isBlank() || channel.name.contains(needle, ignoreCase = true) ||
            channel.keywords.contains(needle, ignoreCase = true)
    }
    item("channel-controls") {
        Column(verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
            Text(stringResource(R.string.image_studio_channels_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            MoReadTextField(state.channelQuery, actions.channelQuery, Modifier.testTag("channel-search"),
                leadingIcon = Icons.Outlined.Search,
                placeholder = stringResource(R.string.image_studio_channel_search))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s),
                verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                MoReadButton(stringResource(R.string.image_studio_channel_new), { actions.editPromptChannel(null) },
                    Modifier.testTag("channel-new"), style = MoReadButtonStyle.Tonal, icon = Icons.Outlined.Add)
                MoReadButton(stringResource(R.string.image_studio_channel_restore), actions.restoreDefaultChannels,
                    Modifier.testTag("channel-restore"), style = MoReadButtonStyle.Outlined)
            }
        }
    }
    state.libraryNotice?.let { notice ->
        item("channel-notice") { AssetNotice(notice.asString(), actions.clearLibraryNotice) }
    }
    if (state.promptChannels.isEmpty()) {
        item("channel-empty") {
            MoReadSection {
                Text(stringResource(R.string.image_studio_channel_empty),
                    Modifier.padding(MoReadSpacing.l), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }
    if (visible.isEmpty()) {
        item("channel-no-match") {
            MoReadSection {
                Text(stringResource(R.string.image_studio_channel_no_match),
                    Modifier.padding(MoReadSpacing.l), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }
    items(visible, key = { it.id }) { channel -> ChannelCard(channel, actions) }
}

@Composable
private fun ChannelCard(channel: StudioPromptChannelEntity, actions: StudioActions) {
    var confirmingDelete by remember(channel.id) { mutableStateOf(false) }
    MoReadSection(modifier = Modifier.testTag("channel-card-${channel.id}")) {
        MoReadSwitchRow(
            title = channel.name,
            checked = channel.enabled,
            onCheckedChange = { actions.togglePromptChannel(channel) },
            subtitle = buildString {
                append(channelTriggerLabel(channel.triggerMode))
                append(" · ")
                append(channelPositionLabel(channel.position))
                if (channel.triggerMode != PromptChannel.TRIGGER_ALWAYS && channel.keywords.isNotBlank()) {
                    append('\n').append(channel.keywords)
                }
            }
        )
        Text(
            channel.content.take(180),
            Modifier.padding(horizontal = MoReadSpacing.l, vertical = MoReadSpacing.xs),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
        Row(Modifier.padding(horizontal = MoReadSpacing.l, vertical = MoReadSpacing.s)) {
            if (channel.builtin) MoReadPill(stringResource(R.string.image_studio_macro_builtin))
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { actions.editPromptChannel(channel) },
                modifier = Modifier.testTag("channel-edit-${channel.id}")) {
                Text(stringResource(R.string.image_studio_edit))
            }
            TextButton(onClick = { confirmingDelete = true },
                modifier = Modifier.testTag("channel-delete-${channel.id}")) {
                Text(stringResource(R.string.image_studio_delete), color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text(stringResource(R.string.image_studio_channel_delete_title, channel.name)) },
            text = { Text(stringResource(R.string.image_studio_channel_delete_hint)) },
            confirmButton = {
                TextButton(onClick = { confirmingDelete = false; actions.deletePromptChannel(channel) }) {
                    Text(stringResource(R.string.image_studio_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) {
                    Text(stringResource(R.string.image_studio_close))
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChannelEditor(channel: StudioPromptChannelEntity, actions: StudioActions) {
    Column(verticalArrangement = Arrangement.spacedBy(MoReadSpacing.l)) {
        MoReadSection {
            Column(Modifier.padding(MoReadSpacing.l), verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
                MoReadTextField(channel.name, { actions.channelDraft(channel.copy(name = it)) },
                    Modifier.testTag("channel-name"),
                    label = stringResource(R.string.image_studio_channel_name))
                Text(stringResource(R.string.image_studio_channel_trigger),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s),
                    verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                    listOf(PromptChannel.TRIGGER_ALWAYS, PromptChannel.TRIGGER_KEYWORD,
                        PromptChannel.TRIGGER_REGEX).forEach { mode ->
                        val active = channel.triggerMode == mode
                        Text(channelTriggerLabel(mode), style = MaterialTheme.typography.labelLarge,
                            color = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clip(CircleShape)
                                .background(if (active) MaterialTheme.colorScheme.primaryContainer
                                else fieldContainerColor())
                                .clickable { actions.channelDraft(channel.copy(triggerMode = mode)) }
                                .padding(horizontal = MoReadSpacing.m, vertical = MoReadSpacing.s)
                                .testTag("channel-mode-$mode"))
                    }
                }
                if (channel.triggerMode != PromptChannel.TRIGGER_ALWAYS) {
                    MoReadTextField(channel.keywords, { actions.channelDraft(channel.copy(keywords = it)) },
                        Modifier.testTag("channel-keywords"),
                        label = stringResource(R.string.image_studio_channel_keywords),
                        supporting = stringResource(R.string.image_studio_channel_keywords_hint),
                        singleLine = false, minLines = 2)
                    MoReadTextField(channel.scanDepth.toString(),
                        { value -> actions.channelDraft(channel.copy(scanDepth = value.filter(Char::isDigit).toIntOrNull() ?: 0)) },
                        Modifier.testTag("channel-scan-depth"),
                        label = stringResource(R.string.image_studio_channel_scan_depth),
                        supporting = stringResource(R.string.image_studio_channel_scan_depth_hint),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                }
                Text(stringResource(R.string.image_studio_channel_position),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s),
                    verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                    listOf(0, 1, 2).forEach { position ->
                        val active = channel.position == position
                        Text(channelPositionLabel(position), style = MaterialTheme.typography.labelLarge,
                            color = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clip(CircleShape)
                                .background(if (active) MaterialTheme.colorScheme.primaryContainer
                                else fieldContainerColor())
                                .clickable { actions.channelDraft(channel.copy(position = position)) }
                                .padding(horizontal = MoReadSpacing.m, vertical = MoReadSpacing.s)
                                .testTag("channel-position-$position"))
                    }
                }
            }
        }
        MoReadSection(title = stringResource(R.string.image_studio_channel_content),
            footer = stringResource(R.string.image_studio_channel_content_hint)) {
            MoReadTextField(channel.content, { actions.channelDraft(channel.copy(content = it)) },
                Modifier.padding(MoReadSpacing.l).testTag("channel-content"),
                singleLine = false, minLines = 10)
        }
    }
}

@Composable
private fun channelTriggerLabel(mode: String): String = stringResource(
    when (mode) {
        PromptChannel.TRIGGER_KEYWORD -> R.string.image_studio_channel_trigger_keyword
        PromptChannel.TRIGGER_REGEX -> R.string.image_studio_channel_trigger_regex
        else -> R.string.image_studio_channel_trigger_always
    }
)

@Composable
private fun channelPositionLabel(position: Int): String = stringResource(
    when (position) {
        0 -> R.string.image_studio_channel_position_prefix
        2 -> R.string.image_studio_channel_position_user
        else -> R.string.image_studio_channel_position_suffix
    }
)

/* ============================== 自定义词条 ============================== */

internal fun LazyListScope.customLexiconPage(state: StudioState, actions: StudioActions) {
    val draft = state.customEntryDraft
    if (draft != null) {
        item("custom-editor") { CustomEntryEditor(draft, actions) }
        return
    }
    val needle = state.customEntryQuery.trim()
    val visible = state.customEntries.filter { entry ->
        needle.isBlank() || entry.tag.contains(needle, ignoreCase = true) ||
            entry.label.contains(needle, ignoreCase = true) ||
            entry.aliases.contains(needle, ignoreCase = true)
    }
    item("custom-controls") {
        Column(verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
            Text(stringResource(R.string.image_studio_custom_lexicon_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            MoReadTextField(state.customEntryQuery, actions.customEntryQuery,
                Modifier.testTag("custom-search"), leadingIcon = Icons.Outlined.Search,
                placeholder = stringResource(R.string.image_studio_custom_search))
            MoReadButton(stringResource(R.string.image_studio_custom_tag_new), { actions.editCustomEntry(null) },
                Modifier.testTag("custom-new"), style = MoReadButtonStyle.Tonal, icon = Icons.Outlined.Add)
        }
    }
    state.libraryNotice?.let { notice ->
        item("custom-notice") { AssetNotice(notice.asString(), actions.clearLibraryNotice) }
    }
    if (visible.isEmpty()) {
        item("custom-empty") {
            MoReadSection {
                Text(stringResource(if (state.customEntries.isEmpty()) R.string.image_studio_custom_empty
                    else R.string.image_studio_custom_no_match),
                    Modifier.padding(MoReadSpacing.l), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }
    items(visible, key = { it.id }) { entry -> CustomEntryCard(entry, actions) }
}

@Composable
private fun CustomEntryCard(entry: StudioLexiconEntryEntity, actions: StudioActions) {
    var confirmingDelete by remember(entry.id) { mutableStateOf(false) }
    MoReadSection(modifier = Modifier.testTag("custom-card-${entry.id}")) {
        Row(Modifier.padding(MoReadSpacing.l), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(entry.tag, style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val detail = listOfNotNull(
                    entry.label.takeIf { it.isNotBlank() },
                    entry.aliases.takeIf { it.isNotBlank() }?.let {
                        stringResource(R.string.image_studio_custom_aliases_value, it)
                    },
                    entry.weight.takeIf { it > 0 }?.let {
                        stringResource(R.string.image_studio_custom_weight_value, it)
                    }
                ).joinToString(" · ")
                if (detail.isNotBlank()) {
                    Text(detail, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                }
            }
            TextButton(onClick = { actions.editCustomEntry(entry) },
                modifier = Modifier.testTag("custom-edit-${entry.id}")) {
                Text(stringResource(R.string.image_studio_edit))
            }
            TextButton(onClick = { confirmingDelete = true },
                modifier = Modifier.testTag("custom-delete-${entry.id}")) {
                Text(stringResource(R.string.image_studio_delete), color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text(stringResource(R.string.image_studio_custom_delete_title, entry.tag)) },
            text = { Text(stringResource(R.string.image_studio_custom_delete_hint)) },
            confirmButton = {
                TextButton(onClick = { confirmingDelete = false; actions.deleteCustomEntry(entry) }) {
                    Text(stringResource(R.string.image_studio_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) {
                    Text(stringResource(R.string.image_studio_close))
                }
            }
        )
    }
}

@Composable
private fun CustomEntryEditor(draft: CustomLexiconDraft, actions: StudioActions) {
    MoReadSection(footer = stringResource(R.string.image_studio_custom_editor_hint)) {
        Column(Modifier.padding(MoReadSpacing.l), verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
            MoReadTextField(draft.tag, { actions.customEntryDraft(draft.copy(tag = it)) },
                Modifier.testTag("custom-tag"), label = stringResource(R.string.image_studio_custom_tag),
                placeholder = stringResource(R.string.image_studio_custom_tag_hint))
            MoReadTextField(draft.label, { actions.customEntryDraft(draft.copy(label = it)) },
                Modifier.testTag("custom-label"), label = stringResource(R.string.image_studio_custom_label))
            MoReadTextField(draft.aliases, { actions.customEntryDraft(draft.copy(aliases = it)) },
                Modifier.testTag("custom-aliases"), label = stringResource(R.string.image_studio_material_aliases),
                supporting = stringResource(R.string.image_studio_custom_alias_hint))
            MoReadTextField(draft.weight.toString(),
                { value -> actions.customEntryDraft(draft.copy(weight = value.filter(Char::isDigit).toIntOrNull() ?: 0)) },
                Modifier.testTag("custom-weight"), label = stringResource(R.string.image_studio_custom_weight),
                supporting = stringResource(R.string.image_studio_custom_weight_hint),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
        }
    }
}

@Composable
private fun AssetNotice(message: String, dismiss: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(moReadMetrics().cardShape)
            .background(fieldContainerColor())
            .padding(start = MoReadSpacing.l, top = MoReadSpacing.s, bottom = MoReadSpacing.s),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            message,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        TextButton(onClick = dismiss) {
            Text(stringResource(R.string.image_studio_close))
        }
    }
}

@Composable
private fun materialCategoryLabel(category: String): String = stringResource(
    when (category) {
        "CHARACTER" -> R.string.image_studio_material_category_character
        "SCENE" -> R.string.image_studio_material_category_scene
        "PROP" -> R.string.image_studio_material_category_prop
        "STYLE" -> R.string.image_studio_material_category_style
        "OTHER" -> R.string.image_studio_material_category_other
        else -> R.string.image_studio_material_category_all
    }
)

/** 服装素材沿用 STYLE 分类存储，卡片标签按形态显示，避免被读成“画风”。 */
@Composable
private fun materialKindLabel(material: com.mozhi.reader.core.database.entity.StudioMaterialEntity): String =
    if (material.kind == MaterialParts.KIND_OUTFIT) {
        stringResource(R.string.image_studio_material_kind_outfit)
    } else {
        materialCategoryLabel(material.category)
    }

@Composable
private fun lexiconCategoryLabel(category: String): String = stringResource(
    when (category) {
        "GENERAL" -> R.string.image_studio_lexicon_category_general
        "CHARACTER" -> R.string.image_studio_lexicon_category_character
        "ARTIST" -> R.string.image_studio_lexicon_category_artist
        "COPYRIGHT" -> R.string.image_studio_lexicon_category_copyright
        "META" -> R.string.image_studio_lexicon_category_meta
        else -> R.string.image_studio_lexicon_category_custom
    }
)
