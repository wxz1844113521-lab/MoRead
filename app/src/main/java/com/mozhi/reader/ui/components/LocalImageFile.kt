package com.mozhi.reader.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun rememberLocalImageFile(path: String?): File? {
    val file by produceState<File?>(null, path) {
        value = withContext(Dispatchers.IO) {
            path?.takeIf(String::isNotBlank)?.let(::File)?.takeIf(File::isFile)
        }
    }
    return file
}
