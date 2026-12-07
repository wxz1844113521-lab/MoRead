package com.mozhi.reader.feature.illustration

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.mozhi.reader.R
import com.mozhi.reader.core.library.BuiltinStudioPresets
import com.mozhi.reader.ui.components.ImageDocumentContract
import com.mozhi.reader.ui.components.ImageDocumentRequest
import com.mozhi.reader.ui.components.MoReadButton
import com.mozhi.reader.ui.components.MoReadButtonStyle
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.asString
import com.mozhi.reader.ui.theme.MoReadSpacing
import com.mozhi.reader.ui.theme.fieldContainerColor
import com.mozhi.reader.ui.theme.moReadMetrics
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 预设页：把工作台里「怎么写提示词」的资料打成一个 JSON 包带走。
 *
 * 导出用系统「另存为」，导入用系统文件选择器；两边都只碰文件，不改动当前书的生成设置。
 * 包内不含插图原图、参考图二进制和 API Key，导入时重名一律追加序号，不覆盖既有资料。
 */
internal fun LazyListScope.presetPage(state: StudioState, actions: StudioActions) {
    item("preset-builtin") { BuiltinPresetSection(state, actions) }
    item("preset-bundle") { PresetBundleSection(state, actions) }
}

/**
 * 内置预设库：随 APK 打包的几组社区配置，点一下就能写进素材、画风和提示词通道。
 *
 * 只做「补齐」，同名条目一律跳过，因此重复点击是安全的；用户自己改过的内容不会被覆盖。
 */
@Composable
private fun BuiltinPresetSection(state: StudioState, actions: StudioActions) {
    MoReadSection(
        title = stringResource(R.string.image_studio_builtin_title),
        icon = Icons.Outlined.AutoAwesome,
        footer = stringResource(R.string.image_studio_builtin_hint)
    ) {
        Column(
            Modifier.padding(MoReadSpacing.l),
            verticalArrangement = Arrangement.spacedBy(MoReadSpacing.l)
        ) {
            BuiltinStudioPresets.PACKS.forEach { pack ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(moReadMetrics().cardShape)
                        .background(fieldContainerColor())
                        .padding(MoReadSpacing.l),
                    verticalArrangement = Arrangement.spacedBy(MoReadSpacing.xs)
                ) {
                    Text(pack.name, style = MaterialTheme.typography.titleSmall)
                    Text(
                        pack.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        stringResource(
                            R.string.image_studio_builtin_count,
                            pack.channels.size, pack.materials.size, pack.styles.size
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    MoReadButton(
                        stringResource(R.string.image_studio_builtin_install),
                        { actions.installBuiltinPreset(pack.id) },
                        Modifier.fillMaxWidth().testTag("preset-builtin-${pack.id}"),
                        style = MoReadButtonStyle.Tonal,
                        enabled = !state.busy
                    )
                }
            }
        }
    }
}

@Composable
private fun PresetBundleSection(state: StudioState, actions: StudioActions) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ImageDocumentContract()) { uri ->
        if (uri != null) scope.launch {
            working = true
            try {
                val text = actions.exportPresetBundle()
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException(
                            context.getString(R.string.image_studio_preset_export_failed))
                    output.use { stream -> stream.write(text.toByteArray(Charsets.UTF_8)) }
                }
                actions.exportPresetDone()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                actions.exportPresetFailed(
                    context.getString(R.string.image_studio_preset_export_failed))
            } finally {
                working = false
            }
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) actions.importPresetBundle(uri)
    }
    val enabled = !working && !state.busy
    MoReadSection(
        title = stringResource(R.string.image_studio_preset_title),
        icon = Icons.Outlined.Inventory2,
        footer = stringResource(R.string.image_studio_preset_hint)
    ) {
        Column(
            Modifier.padding(MoReadSpacing.l),
            verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                MoReadButton(
                    stringResource(R.string.image_studio_preset_export),
                    {
                        export.launch(ImageDocumentRequest(
                            presetFileName(), "application/json"))
                    },
                    Modifier.weight(1f).testTag("preset-export"),
                    style = MoReadButtonStyle.Tonal,
                    icon = Icons.Outlined.Upload,
                    enabled = enabled
                )
                MoReadButton(
                    stringResource(R.string.image_studio_preset_import),
                    { import.launch("application/json") },
                    Modifier.weight(1f).testTag("preset-import"),
                    style = MoReadButtonStyle.Outlined,
                    icon = Icons.Outlined.Download,
                    enabled = enabled
                )
            }
            if (working) Hint(stringResource(R.string.image_studio_preset_working))
            state.presetNotice?.let { notice ->
                val shape = moReadMetrics().cardShape
                Row(
                    Modifier.fillMaxWidth().clip(shape).background(fieldContainerColor())
                        .padding(start = MoReadSpacing.l, end = MoReadSpacing.xs,
                            top = MoReadSpacing.xs, bottom = MoReadSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        notice.asString(),
                        Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    IconButton(
                        onClick = actions.clearPresetNotice,
                        modifier = Modifier.testTag("preset-notice-close")
                    ) {
                        Icon(Icons.Outlined.Close,
                            stringResource(R.string.image_studio_preset_notice_close))
                    }
                }
            }
        }
    }
}

/** 默认文件名带上日期，连续导出多份时不容易互相覆盖。 */
private fun presetFileName(): String {
    val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
    return "moread-presets-$stamp.json"
}
