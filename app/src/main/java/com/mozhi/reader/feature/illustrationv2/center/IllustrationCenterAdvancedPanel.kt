package com.mozhi.reader.feature.illustrationv2.center

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.R
import com.mozhi.reader.ai.director.PromptLayerPreview
import com.mozhi.reader.core.illustration.vision.PromptWeightStore
import com.mozhi.reader.core.illustration.vision.WeightedTag
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PromptWeightState(
    val bookId: Long = 0L,
    val chapterIndex: Int = -1,
    val weights: List<WeightedTag> = emptyList(),
    val maskPath: String? = null,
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
            val mask = withContext(Dispatchers.IO) { runtime.maskFile(bookId).takeIf(File::isFile)?.absolutePath }
            if (mutable.value.bookId == bookId) mutable.value = mutable.value.copy(weights = weights, maskPath = mask)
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

    /** Saves an 8x8 cell mask as a white-on-black PNG at a stable book path (usable for NovelAI infill). */
    fun saveMask(bookId: Long, cells: List<Boolean>) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val size = 512
                    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                    for (y in 0 until size) for (x in 0 until size) {
                        val cell = (y * 8 / size) * 8 + (x * 8 / size)
                        val white = cells.getOrElse(cell) { false }
                        bitmap.setPixel(x, y, if (white) 0xFFFFFFFF.toInt() else 0xFF000000.toInt())
                    }
                    val file = runtime.maskFile(bookId)
                    file.parentFile?.mkdirs()
                    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    bitmap.recycle()
                    file.absolutePath
                }
            }.onSuccess { path ->
                if (mutable.value.bookId == bookId) mutable.value = mutable.value.copy(maskPath = path, error = null)
            }.onFailure { error ->
                if (mutable.value.bookId == bookId) mutable.value = mutable.value.copy(error = error.message)
            }
        }
    }

    fun clearMask(bookId: Long) {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { runtime.maskFile(bookId).delete() } }
            if (mutable.value.bookId == bookId) mutable.value = mutable.value.copy(maskPath = null, error = null)
        }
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
    var previewExpanded by remember { mutableStateOf(false) }
    IllustrationSettingsCard(
        title = stringResource(R.string.advanced_panel_title),
        subtitle = stringResource(R.string.advanced_panel_subtitle)
    ) {
        Text(stringResource(R.string.advanced_weight_heading),
            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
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
            }, modifier = Modifier.testTag("advanced-weight-add")) {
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
            Text(stringResource(R.string.advanced_effective_tags, PromptWeightStore.render(state.weights)),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
        }
        HorizontalDivider()
        Text(stringResource(R.string.advanced_mask_heading),
            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
        Row(verticalAlignment = Alignment.CenterVertically) {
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
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.advanced_preview_heading),
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f))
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
                Text(stringResource(R.string.advanced_preview_meta, preview.layers.size,
                    preview.conflicts.size, preview.unresolvedVariables.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                preview.layers.forEach { layer ->
                    Surface(shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Text("${layer.layer.label} · ${layer.title}",
                                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                            Text(layer.source, style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (preview.conflicts.isNotEmpty()) {
                    preview.conflicts.forEach { conflict ->
                        Text("冲突：${conflict.description}", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error)
                    }
                }
                if (preview.unresolvedVariables.isNotEmpty()) {
                    Text(stringResource(R.string.advanced_preview_unresolved,
                        preview.unresolvedVariables.joinToString("、") { "{{${it}}}" }),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
                Surface(shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Text(
                        preview.resolvedPrompt,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = if (previewExpanded) Int.MAX_VALUE else 8,
                        overflow = if (previewExpanded) TextOverflow.Clip else TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().padding(10.dp).testTag("advanced-prompt-preview")
                    )
                }
                TextButton(onClick = { previewExpanded = !previewExpanded },
                    modifier = Modifier.testTag("advanced-preview-toggle")) {
                    Text(stringResource(if (previewExpanded) R.string.advanced_preview_collapse
                        else R.string.advanced_preview_expand))
                }
            }
        }
    }
    if (maskDialog) MaskPainterDialog(
        onDismiss = { maskDialog = false },
        onSave = { cells -> viewModel.saveMask(center.bookId, cells); maskDialog = false }
    )
}

@Composable
private fun MaskPainterDialog(onDismiss: () -> Unit, onSave: (List<Boolean>) -> Unit) {
    val cells = remember { mutableStateListOf<Boolean>().apply { repeat(64) { add(false) } } }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.advanced_mask_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.advanced_mask_dialog_note), style = MaterialTheme.typography.bodySmall)
                for (row in 0 until 8) {
                    Row {
                        for (col in 0 until 8) {
                            val index = row * 8 + col
                            Box(Modifier.size(30.dp).padding(1.dp).background(
                                if (cells[index]) Color.White else Color(0xFF333333)).clickable { cells[index] = !cells[index] })
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(cells.toList()) },
            modifier = Modifier.testTag("advanced-mask-save")) { Text(stringResource(R.string.advanced_mask_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.advanced_close)) } })
}