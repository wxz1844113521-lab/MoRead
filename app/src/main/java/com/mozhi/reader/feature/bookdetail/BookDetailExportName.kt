package com.mozhi.reader.feature.bookdetail

internal fun String.safeExportName(): String =
    trim().replace(Regex("[\\\\/:*?\"<>|]"), "_").take(80).ifBlank { "MoRead-Book" }
