package com.mozhi.reader.feature.reader.stage

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontFamily
import com.mozhi.reader.core.datastore.ReaderSettings
import com.mozhi.reader.core.datastore.StageTypeface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Resolves fonts off the composition thread. Custom faces touch the file system, so the first
 * frame uses the default family and swaps once the real face is ready.
 */
@Composable
internal fun rememberStageFonts(
    settings: ReaderSettings,
    typeface: StageTypeface,
    brush: Boolean
): StageFonts {
    var fonts by remember { mutableStateOf(StageFonts(FontFamily.Default)) }
    LaunchedEffect(settings.font, settings.customFontPath, typeface, brush) {
        fonts = withContext(Dispatchers.IO) {
            stageFonts(settings, typeface).copy(brush = StageBrushFamily.takeIf { brush })
        }
    }
    return fonts
}
