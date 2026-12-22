package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.i18n.resolve
import com.mozhi.reader.feature.settings.ImageModelCatalogState
import com.mozhi.reader.ui.components.MoReadBottomSheet

private val IMAGE_MODEL_KEYWORDS = listOf(
    "image", "img", "flux", "sdxl", "sd3", "sd-", "stable-diffusion",
    "dall", "imagen", "nai-diffusion", "novelai", "midjourney", "ideogram",
    "recraft", "kolors", "cogview", "wanx", "seedream", "jimeng", "aurora",
    "grok-imagine", "gpt-image", "gemini-2.5-flash-image", "diffusion", "kandinsky",
    "playground", "hunyuan-image", "hidream", "chroma", "anima", "illustrious", "pony"
)

/** Heuristic classifier used by the model picker's「仅看生图模型 / 全部」filter. */
internal fun isLikelyImageModel(modelName: String): Boolean {
    val lower = modelName.trim().lowercase()
    if (lower.isEmpty()) return false
    return IMAGE_MODEL_KEYWORDS.any { lower.contains(it) }
}

internal fun filterModelCatalog(
    models: List<String>,
    query: String,
    imageOnly: Boolean
): List<String> {
    val needle = query.trim().lowercase()
    return models.filter { name ->
        val matchesQuery = needle.isEmpty() || name.lowercase().contains(needle)
        val matchesType = !imageOnly || isLikelyImageModel(name)
        matchesQuery && matchesType
    }
}

/** Paper-ink bottom-sheet model picker with live search, image-only filter, and left-aligned single-line rows. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModelCatalogSheet(
    catalog: ImageModelCatalogState,
    selectedModel: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    if (!catalog.visible) return
    val context = LocalContext.current
    val localizedError = catalog.localizedError
    val catalogError = catalog.error
    val hasLikelyImageModels = remember(catalog.models) { catalog.models.any(::isLikelyImageModel) }
    var searchQuery by remember(catalog.models) { mutableStateOf("") }
    var imageOnly by remember(catalog.models) { mutableStateOf(hasLikelyImageModels) }
    val filtered = remember(catalog.models, searchQuery, imageOnly) {
        filterModelCatalog(catalog.models, searchQuery, imageOnly)
    }

    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 18.dp)
                .testTag("model-catalog-sheet"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.multiprovider_center_model_dialog_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("model-catalog-close")) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.multiprovider_center_close))
                }
            }

            when {
                catalog.loading -> Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(
                        stringResource(R.string.multiprovider_center_model_dialog_loading),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                localizedError != null -> Text(
                    localizedError.resolve(context),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
                catalog.models.isEmpty() -> Text(
                    when {
                        !catalogError.isNullOrBlank() ->
                            stringResource(R.string.multiprovider_center_model_dialog_error, catalogError.orEmpty())
                        catalogError != null -> stringResource(R.string.multiprovider_center_model_dialog_failed)
                        else -> stringResource(R.string.multiprovider_center_model_dialog_empty)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (catalogError != null) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
                else -> {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(stringResource(R.string.v1398_model_picker_search_hint), maxLines = 1) },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        trailingIcon = if (searchQuery.isNotEmpty()) {
                            {
                                IconButton(onClick = { searchQuery = "" }, modifier = Modifier.testTag("model-catalog-search-clear")) {
                                    Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                            }
                        } else null,
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().testTag("model-catalog-search")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = imageOnly,
                            onClick = { imageOnly = true },
                            label = { Text(stringResource(R.string.v1398_model_picker_filter_image), maxLines = 1) },
                            modifier = Modifier.testTag("model-catalog-filter-image")
                        )
                        FilterChip(
                            selected = !imageOnly,
                            onClick = { imageOnly = false },
                            label = { Text(stringResource(R.string.v1398_model_picker_filter_all, catalog.models.size), maxLines = 1) },
                            modifier = Modifier.testTag("model-catalog-filter-all")
                        )
                    }
                    if (filtered.isEmpty()) {
                        Text(
                            text = stringResource(R.string.v1398_model_picker_no_match),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 16.dp).testTag("model-catalog-empty")
                        )
                    } else {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            LazyColumn(modifier = Modifier.heightIn(max = 340.dp).testTag("model-catalog-list")) {
                                itemsIndexed(filtered, key = { idx, name -> "$idx:$name" }) { index, name ->
                                    if (index > 0) {
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                            modifier = Modifier.padding(horizontal = 14.dp)
                                        )
                                    }
                                    val isSelected = name == selectedModel
                                    val likelyImage = isLikelyImageModel(name)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onSelect(name) }
                                            .padding(horizontal = 14.dp, vertical = 12.dp)
                                            .testTag("center-model-option-$name"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (isSelected) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = if (likelyImage) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                                            else MaterialTheme.colorScheme.surfaceContainerHighest
                                        ) {
                                            Text(
                                                text = stringResource(
                                                    if (likelyImage) R.string.v1398_model_picker_tag_image
                                                    else R.string.v1398_model_picker_tag_general
                                                ),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (likelyImage) MaterialTheme.colorScheme.onPrimaryContainer
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                        if (isSelected) {
                                            Icon(
                                                Icons.Outlined.Check,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp).testTag("center-model-selected-$name")
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.multiprovider_center_close))
                }
            }
        }
    }
}
