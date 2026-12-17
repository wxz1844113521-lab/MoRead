package com.mozhi.reader.feature.illustrationv2.center

import com.mozhi.reader.feature.illustrationv2.FoldSection

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.R
import com.mozhi.reader.ai.director.PromptLayerPreview
import com.mozhi.reader.core.illustration.vision.PromptWeightStore
import com.mozhi.reader.core.illustration.vision.VibeReferenceItem
import com.mozhi.reader.core.illustration.vision.VibeTransferStore
import com.mozhi.reader.core.illustration.vision.WeightedTag
import com.mozhi.reader.core.illustration.vision.vibeKey
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class PromptWeightState(
    val bookId: Long = 0L,
    val chapterIndex: Int = -1,
    val weights: List<WeightedTag> = emptyList(),
    val vibeItems: List<VibeReferenceItem> = emptyList(),
    val maskPath: String? = null,
    val maskStrength: Float = MASK_DEFAULT_STRENGTH,
    val preview: PromptLayerPreview? = null,
    val previewLoading: Boolean = false,
    val previewError: String? = null,
    val error: String? = null
)

@HiltViewModel
class IllustrationAdvancedViewModel @Inject constructor(
    private val runtime: NovelAiIllustrationRuntime,
    @ApplicationContext private val context: Context
) : ViewModel() {
    private val mutable = MutableStateFlow(PromptWeightState())
    val state = mutable.asStateFlow()
    private val vibeStore = VibeTransferStore(File(context.filesDir, "nai-vision/vibe-transfer-v1.json"))
    private val vibeSaveMutex = Mutex()
    private var openedBook = -1L
    private var openedChapter = -1

    fun open(bookId: Long, chapterIndex: Int = 0) {
        if (bookId <= 0L) return
        if (bookId == openedBook && chapterIndex == openedChapter && mutable.value.bookId == bookId) return
        openedBook = bookId
        openedChapter = chapterIndex
        mutable.value = PromptWeightState(bookId = bookId, chapterIndex = chapterIndex)
        viewModelScope.launch {
            val weights = withContext(Dispatchers.IO) { runtime.promptWeights.forBook(bookId) }
            val vibeItems = withContext(Dispatchers.IO) { vibeStore.forBook(bookId) }
            val mask = withContext(Dispatchers.IO) { runtime.maskFile(bookId).takeIf(File::isFile)?.absolutePath }
            val maskStrength = if (mask != null) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        maskStrengthFile(bookId).takeIf(File::isFile)?.readText()?.trim()?.toFloatOrNull()
                    }.getOrNull()?.coerceIn(0f, 1f) ?: MASK_DEFAULT_STRENGTH
                }
            } else MASK_DEFAULT_STRENGTH
            if (mutable.value.bookId == bookId) mutable.value = mutable.value.copy(
                weights = weights, vibeItems = vibeItems, maskPath = mask, maskStrength = maskStrength)
            refreshPreview(bookId, chapterIndex)
        }
    }

    fun addWeight(bookId: Long, tag: String, weight: String) {
        val clean = tag.trim()
        if (clean.isEmpty()) return
        val w = weight.toFloatOrNull() ?: 1f
        val next = mutable.value.weights.filterNot { it.tag.equals(clean, ignoreCase = true) } +
            WeightedTag(clean, w.coerceIn(0.1f, 2f))
        saveWeights(bookId, next)
    }

    fun removeWeight(bookId: Long, tag: String) {
        saveWeights(bookId, mutable.value.weights.filterNot { it.tag == tag })
    }

    private fun saveWeights(bookId: Long, weights: List<WeightedTag>) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { runtime.promptWeights.saveForBook(bookId, weights) }
            }.onSuccess {
                if (mutable.value.bookId == bookId) mutable.value = mutable.value.copy(weights = weights, error = null)
                refreshPreview(bookId, mutable.value.chapterIndex)
            }.onFailure { error ->
                if (mutable.value.bookId == bookId) mutable.value = mutable.value.copy(error = error.message)
            }
        }
    }

    fun refreshPreview(bookId: Long = mutable.value.bookId, chapterIndex: Int = mutable.value.chapterIndex) {
        if (bookId <= 0L) return
        val target = chapterIndex.coerceAtLeast(0)
        viewModelScope.launch {
            if (mutable.value.bookId == bookId) mutable.value = mutable.value.copy(previewLoading = true, previewError = null)
            runCatching {
                withContext(Dispatchers.IO) { runtime.previewPromptLayers(bookId, target) }
            }.onSuccess { preview ->
                if (mutable.value.bookId == bookId) mutable.value = mutable.value.copy(
                    preview = preview, previewLoading = false, previewError = null)
            }.onFailure { error ->
                if (mutable.value.bookId == bookId) mutable.value = mutable.value.copy(
                    previewLoading = false, previewError = error.message ?: error.javaClass.simpleName)
            }
        }
    }

    /** Saves a 64-aligned white-on-black PNG mask plus its redraw strength at a stable book path. */
    fun saveMask(bookId: Long, payload: MaskSavePayload) {
        val strength = payload.strength.coerceIn(0f, 1f)
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    require(isValidMaskSize(payload.width, payload.height)) {
                        "mask dimensions must be 64-pixel aligned"
                    }
                    val pixels = renderMaskPixels(payload.grid, payload.width, payload.height)
                    val bitmap = Bitmap.createBitmap(pixels, payload.width, payload.height, Bitmap.Config.ARGB_8888)
                    val file = runtime.maskFile(bookId)
                    file.parentFile?.mkdirs()
                    try {
                        file.outputStream().use { out ->
                            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                                "mask png encoding failed"
                            }
                        }
                    } finally {
                        bitmap.recycle()
                    }
                    maskStrengthFile(bookId).writeText(strength.toString())
                    file.absolutePath
                }
            }.onSuccess { path ->
                if (mutable.value.bookId == bookId) mutable.value = mutable.value.copy(
                    maskPath = path, maskStrength = strength, error = null)
            }.onFailure { error ->
                if (mutable.value.bookId == bookId) mutable.value = mutable.value.copy(error = error.message)
            }
        }
    }

    fun clearMask(bookId: Long) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    runtime.maskFile(bookId).delete()
                    maskStrengthFile(bookId).delete()
                }
            }
            if (mutable.value.bookId == bookId) mutable.value = mutable.value.copy(maskPath = null, error = null)
        }
    }

    fun addVibeReference(bookId: Long, assetId: String, imagePath: String) {
        if (mutable.value.bookId != bookId || mutable.value.vibeItems.size >= VibeTransferStore.MAX_ITEMS) return
        val item = VibeReferenceItem(assetId = assetId, imagePath = imagePath)
        if (item.vibeKey.isBlank() || mutable.value.vibeItems.any { it.vibeKey == item.vibeKey }) return
        applyVibeItems(bookId, mutable.value.vibeItems + item, persist = true)
    }

    fun removeVibeReference(bookId: Long, item: VibeReferenceItem) {
        applyVibeItems(bookId, mutable.value.vibeItems.filterNot { it.vibeKey == item.vibeKey }, persist = true)
    }

    fun setVibeReferenceEnabled(bookId: Long, item: VibeReferenceItem, enabled: Boolean) =
        updateVibeItem(bookId, item, persist = true) { it.copy(enabled = enabled) }

    fun setVibeInformationExtracted(bookId: Long, item: VibeReferenceItem, value: Float) =
        updateVibeItem(bookId, item) { it.copy(informationExtracted = VibeTransferStore.clampInformationExtracted(value)) }

    fun setVibeReferenceStrength(bookId: Long, item: VibeReferenceItem, value: Float) =
        updateVibeItem(bookId, item) { it.copy(referenceStrength = VibeTransferStore.clampReferenceStrength(value)) }

    fun commitVibeReferences(bookId: Long) { if (mutable.value.bookId == bookId) persistVibe(bookId) }

    private fun updateVibeItem(bookId: Long, item: VibeReferenceItem, persist: Boolean = false,
        transform: (VibeReferenceItem) -> VibeReferenceItem) {
        if (mutable.value.bookId != bookId) return
        val next = mutable.value.vibeItems.map { if (it.vibeKey == item.vibeKey) transform(it) else it }
        mutable.value = mutable.value.copy(vibeItems = VibeTransferStore.normalize(next), error = null)
        if (persist) persistVibe(bookId)
    }

    private fun applyVibeItems(bookId: Long, items: List<VibeReferenceItem>, persist: Boolean) {
        if (mutable.value.bookId != bookId) return
        mutable.value = mutable.value.copy(vibeItems = VibeTransferStore.normalize(items), error = null)
        if (persist) persistVibe(bookId)
    }

    private fun persistVibe(bookId: Long) {
        viewModelScope.launch {
            vibeSaveMutex.withLock {
                if (mutable.value.bookId != bookId) return@withLock
                runCatching { withContext(Dispatchers.IO) { vibeStore.saveForBook(bookId, mutable.value.vibeItems) } }
                    .onSuccess { saved -> if (mutable.value.bookId == bookId) mutable.value = mutable.value.copy(vibeItems = saved) }
                    .onFailure { error -> if (mutable.value.bookId == bookId) mutable.value = mutable.value.copy(error = error.message) }
            }
        }
    }

    private fun maskStrengthFile(bookId: Long): File {
        val mask = runtime.maskFile(bookId)
        return File(mask.parentFile, mask.nameWithoutExtension + ".strength")
    }
}

@Composable
internal fun IllustrationCenterAdvancedPanel(
    center: IllustrationCenterState,
    viewModel: IllustrationAdvancedViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(center.bookId, center.chapterIndex) { viewModel.open(center.bookId, center.chapterIndex) }
    var tag by remember { mutableStateOf("") }
    var weight by remember { mutableStateOf("1.0") }
    var maskDialog by remember { mutableStateOf(false) }
    var vibeSheet by remember { mutableStateOf(false) }
    var previewExpanded by remember { mutableStateOf(false) }
    val previewSummary = state.preview?.let { preview ->
        stringResource(R.string.ui_r3_advanced_preview_summary_data, preview.layers.size,
            preview.conflicts.size, preview.unresolvedVariables.size)
    } ?: stringResource(R.string.ui_r3_advanced_preview_summary)
    val vibeSummary = if (state.vibeItems.isEmpty()) stringResource(R.string.advanced_vibe_none)
    else stringResource(R.string.advanced_vibe_summary, state.vibeItems.size,
        VibeTransferStore.MAX_ITEMS, state.vibeItems.count { it.enabled })
    val maskTargets = center.gallery
        .filter { it.imagePath.isNotBlank() }
        .take(12)
        .map { item ->
            MaskReferenceTarget(
                id = item.id,
                label = item.displayName.ifBlank { "#${item.id}" },
                width = item.pixelWidth,
                height = item.pixelHeight
            )
        }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FoldSection(
            title = stringResource(R.string.advanced_weight_heading),
            summary = if (state.weights.isEmpty()) stringResource(R.string.advanced_weight_note)
            else stringResource(R.string.advanced_weight_summary, state.weights.size,
                PromptWeightStore.render(state.weights)),
            initiallyExpanded = false,
            testTag = "advanced-section-weights"
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.advanced_weight_note),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(tag, { tag = it }, singleLine = true,
                    label = { Text(stringResource(R.string.advanced_weight_tag)) },
                    placeholder = { Text(stringResource(R.string.advanced_weight_tag_hint)) },
                    modifier = Modifier.fillMaxWidth().testTag("advanced-weight-tag"))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(weight, { weight = it.filter { ch -> ch.isDigit() || ch == '.' }.take(4) },
                        singleLine = true, label = { Text(stringResource(R.string.advanced_weight_value)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f).testTag("advanced-weight-value"))
                    OutlinedButton(enabled = center.hasBook && tag.isNotBlank(), onClick = {
                        viewModel.addWeight(center.bookId, tag, weight); tag = ""
                    }, modifier = Modifier.height(56.dp).testTag("advanced-weight-add")) {
                        Text(stringResource(R.string.advanced_weight_add))
                    }
                }
                state.weights.forEach { item ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${item.tag} · ${"%.2f".format(item.weight)}",
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = { viewModel.removeWeight(center.bookId, item.tag) }) {
                            Text(stringResource(R.string.advanced_remove))
                        }
                    }
                }
                if (state.weights.isNotEmpty()) {
                    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Text(stringResource(R.string.advanced_effective_tags, PromptWeightStore.render(state.weights)),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                    }
                }
            }
        }
        FoldSection(
            title = stringResource(R.string.advanced_mask_heading),
            summary = stringResource(if (state.maskPath != null) R.string.advanced_mask_saved
                else R.string.advanced_mask_none),
            initiallyExpanded = false,
            testTag = "advanced-section-mask"
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.maskPath != null) {
                        coil3.compose.AsyncImage(model = File(state.maskPath),
                            contentDescription = stringResource(R.string.advanced_mask_saved_content_desc),
                            modifier = Modifier.size(44.dp).padding(end = 8.dp))
                    }
                    Text(
                        stringResource(if (state.maskPath != null) R.string.advanced_mask_saved
                            else R.string.advanced_mask_none),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.maskPath != null) MaterialTheme.colorScheme.secondary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (state.maskPath != null) TextButton(
                        onClick = { viewModel.clearMask(center.bookId) },
                        modifier = Modifier.testTag("advanced-mask-clear")
                    ) { Text(stringResource(R.string.advanced_mask_clear)) }
                }
                OutlinedButton(enabled = center.hasBook, onClick = { maskDialog = true },
                    modifier = Modifier.fillMaxWidth().testTag("advanced-mask-open")) {
                    Text(stringResource(if (state.maskPath != null) R.string.advanced_mask_redraw
                        else R.string.advanced_mask_open))
                }
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall) }
            }
        }
        FoldSection(
            title = stringResource(R.string.advanced_vibe_heading),
            summary = vibeSummary,
            initiallyExpanded = false,
            testTag = "advanced-section-vibe"
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.advanced_vibe_note), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(enabled = center.hasBook, onClick = { vibeSheet = true },
                    modifier = Modifier.fillMaxWidth().testTag("advanced-vibe-open")) {
                    Text(stringResource(R.string.advanced_vibe_open))
                }
            }
        }
        FoldSection(
            title = stringResource(R.string.ui_r3_advanced_preview_heading),
            summary = previewSummary,
            initiallyExpanded = false,
            testTag = "advanced-section-preview"
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.advanced_preview_subtitle), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    TextButton(onClick = { viewModel.refreshPreview() },
                        modifier = Modifier.testTag("advanced-preview-refresh")) {
                        Text(stringResource(R.string.advanced_preview_refresh))
                    }
                }
                val preview = state.preview
                val previewError = state.previewError
                when {
                    state.previewLoading && preview == null -> Text(stringResource(R.string.advanced_preview_loading),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    previewError != null -> Text(stringResource(R.string.advanced_preview_failed, previewError),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    preview != null -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PreviewMetaChip(stringResource(R.string.advanced_preview_meta, preview.layers.size,
                                preview.conflicts.size, preview.unresolvedVariables.size).substringBefore("·").trim())
                            PreviewMetaChip(stringResource(R.string.advanced_preview_conflicts_chip,
                                preview.conflicts.size))
                            PreviewMetaChip(stringResource(R.string.advanced_preview_unresolved_chip,
                                preview.unresolvedVariables.size))
                        }
                        preview.layers.forEach { layer ->
                            Surface(shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = androidx.compose.foundation.BorderStroke(1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))) {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)) {
                                    Text(layer.title.ifBlank { layer.layer.label },
                                        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                                    Text(layer.source, style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        if (preview.conflicts.isNotEmpty()) {
                            preview.conflicts.forEach { conflict ->
                                Text(stringResource(R.string.advanced_preview_conflict_line, conflict.description),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error)
                            }
                        }
                        if (preview.unresolvedVariables.isNotEmpty()) {
                            Text(stringResource(R.string.advanced_preview_unresolved,
                                preview.unresolvedVariables.joinToString("、") { "{{${it}}}" }),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                        }
                        Surface(shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = androidx.compose.foundation.BorderStroke(1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))) {
                            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(stringResource(R.string.advanced_preview_final_heading),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium)
                                Text(
                                    preview.resolvedPrompt.replace(Regex("(?m)^#{1,6}\\s*"), ""),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, lineHeight = 18.sp),
                                    maxLines = if (previewExpanded) Int.MAX_VALUE else 10,
                                    overflow = if (previewExpanded) TextOverflow.Clip else TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth().testTag("advanced-prompt-preview")
                                )
                            }
                        }
                        TextButton(onClick = { previewExpanded = !previewExpanded },
                            modifier = Modifier.testTag("advanced-preview-toggle")) {
                            Text((if (previewExpanded) stringResource(R.string.advanced_preview_collapse)
                                else stringResource(R.string.advanced_preview_expand)) + if (previewExpanded) " ▴" else " ▾")
                        }
                    }
                }
            }
        }
    }
    if (maskDialog) MaskEditorDialog(
        targets = maskTargets,
        initialStrength = state.maskStrength,
        onDismiss = { maskDialog = false },
        onSave = { payload ->
            viewModel.saveMask(center.bookId, payload)
            maskDialog = false
        }
    )
    if (vibeSheet) VibeTransferSheet(
        references = state.vibeItems,
        gallery = center.gallery,
        onAdd = { entity -> viewModel.addVibeReference(center.bookId, "gallery:${entity.id}", entity.imagePath) },
        onRemove = { item -> viewModel.removeVibeReference(center.bookId, item) },
        onToggle = { item, enabled -> viewModel.setVibeReferenceEnabled(center.bookId, item, enabled) },
        onInformationExtractedChange = { item, value -> viewModel.setVibeInformationExtracted(center.bookId, item, value) },
        onReferenceStrengthChange = { item, value -> viewModel.setVibeReferenceStrength(center.bookId, item, value) },
        onCommitChanges = { viewModel.commitVibeReferences(center.bookId) },
        onDismiss = { vibeSheet = false }
    )
}

@Composable
private fun PreviewMetaChip(text: String) {
    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Text(text, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
    }
}