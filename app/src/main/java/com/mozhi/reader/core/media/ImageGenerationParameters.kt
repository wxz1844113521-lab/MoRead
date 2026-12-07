package com.mozhi.reader.core.media

/**
 * 生成 A1111 兼容的参数文本，供 PNG `parameters` / EXIF `UserComment` 使用。
 *
 * 布局与 Automatic1111 一致：正向提示词、空行、`Negative prompt:`、单行参数表；
 * 外部看图器与 ComfyUI 的 `importA1111` 都能直接解析。
 */
object ImageGenerationParameters {
    fun format(
        prompt: String,
        negative: String = "",
        steps: Int? = null,
        sampler: String = "",
        scale: Float? = null,
        seed: Long? = null,
        width: Int = 0,
        height: Int = 0,
        model: String = "",
        engine: String = ""
    ): String {
        val lines = ArrayList<String>()
        lines += prompt.trim()
        if (negative.isNotBlank()) {
            lines += ""
            lines += "Negative prompt: ${negative.trim()}"
        }
        val pairs = ArrayList<String>()
        if (steps != null && steps > 0) pairs += "Steps: $steps"
        if (sampler.isNotBlank()) pairs += "Sampler: ${sampler.trim()}"
        if (scale != null) pairs += "CFG scale: ${trimFloat(scale)}"
        if (seed != null) pairs += "Seed: $seed"
        if (width > 0 && height > 0) pairs += "Size: ${width}x${height}"
        if (model.isNotBlank()) pairs += "Model: ${model.trim()}"
        if (engine.isNotBlank()) pairs += "Engine: ${engine.trim()}"
        if (pairs.isNotEmpty()) lines += pairs.joinToString(", ")
        return lines.joinToString("\n").trim()
    }

    /** 与 A1111 一致：整数不带小数点，其余最多两位并去掉尾随 0（5.50 → 5.5）。 */
    private fun trimFloat(value: Float): String {
        if (value == value.toLong().toFloat()) return value.toLong().toString()
        return String.format(java.util.Locale.US, "%.2f", value)
            .trimEnd('0')
            .trimEnd('.')
    }
}
