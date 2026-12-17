package com.mozhi.reader.ai.client

/**
 * NovelAI 要求宽高为 64 的倍数；单边上限 2048，且总面积不得超过 1536x2048。
 * 非法输入回落竖版 832x1216；超出面积时等比缩小后再对齐。
 */
internal fun parseNovelAiSize(size: String, maxPixelArea: Long): Pair<Int, Int> {
    val parts = size.lowercase().split('x', '×')
    val width = parts.getOrNull(0)?.trim()?.toIntOrNull()
    val height = parts.getOrNull(1)?.trim()?.toIntOrNull()
    if (width == null || height == null || width <= 0 || height <= 0) return 832 to 1216
    if (maxPixelArea <= NovelAiImageClient.FREE_TIER_MAX_PIXEL_AREA) {
        if (width == 1536 && height == 1024) return 1216 to 832
        if (width == 1024 && height == 1536) return 832 to 1216
    }
    fun align(value: Int): Int = (value / 64 * 64).coerceIn(64, 2048)
    var w = align(width)
    var h = align(height)
    while (w.toLong() * h > maxPixelArea) {
        val scale = kotlin.math.sqrt(maxPixelArea.toDouble() / (w.toLong() * h)).toFloat() * 0.99f
        val nextW = align((w * scale).toInt())
        val nextH = align((h * scale).toInt())
        if (nextW == w && nextH == h) break
        w = nextW
        h = nextH
    }
    return w to h
}

internal data class RasterDimensions(val width: Int, val height: Int)

internal const val NOVELAI_MASK_ASPECT_TOLERANCE = 0.05

/** Reads dimensions from PNG IHDR or JPEG SOF headers without decoding pixel data. */
internal fun parseRasterDimensions(bytes: ByteArray): RasterDimensions? {
    if (bytes.size >= 24 &&
        bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
        bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() &&
        bytes[4] == 0x0D.toByte() && bytes[5] == 0x0A.toByte() &&
        bytes[6] == 0x1A.toByte() && bytes[7] == 0x0A.toByte() &&
        bytes[12] == 'I'.code.toByte() && bytes[13] == 'H'.code.toByte() &&
        bytes[14] == 'D'.code.toByte() && bytes[15] == 'R'.code.toByte()
    ) {
        val width = readU32BigEndian(bytes, 16)
        val height = readU32BigEndian(bytes, 20)
        if (width in 1..Int.MAX_VALUE && height in 1..Int.MAX_VALUE) return RasterDimensions(width, height)
    }
    if (bytes.size >= 4 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) {
        var offset = 2
        while (offset + 3 < bytes.size) {
            if (bytes[offset] != 0xFF.toByte()) {
                offset++
                continue
            }
            val marker = bytes[offset + 1].toInt() and 0xFF
            if (marker == 0xFF) {
                offset++
                continue
            }
            if (marker == 0xD8 || marker == 0xD9 || marker == 0x01 || marker in 0xD0..0xD7) {
                offset += 2
                continue
            }
            val length = readU16BigEndian(bytes, offset + 2)
            if (length < 2) break
            val isStartOfFrame = marker in setOf(
                0xC0, 0xC1, 0xC2, 0xC3, 0xC5, 0xC6, 0xC7,
                0xC9, 0xCA, 0xCB, 0xCD, 0xCE, 0xCF
            )
            if (isStartOfFrame) {
                if (offset + 8 >= bytes.size) break
                val height = readU16BigEndian(bytes, offset + 5)
                val width = readU16BigEndian(bytes, offset + 7)
                if (width > 0 && height > 0) return RasterDimensions(width, height)
                break
            }
            offset += 2 + length
        }
    }
    return null
}

internal fun aspectRatioMismatch(first: RasterDimensions, second: RasterDimensions): Double {
    if (first.width <= 0 || first.height <= 0 || second.width <= 0 || second.height <= 0) return 1.0
    val firstRatio = first.width.toDouble() / first.height
    val secondRatio = second.width.toDouble() / second.height
    return kotlin.math.abs(firstRatio - secondRatio) / maxOf(firstRatio, secondRatio)
}

/**
 * NovelAI infill expects a 64-aligned mask whose aspect ratio matches both the requested
 * canvas and (when readable) the source image, otherwise repaint regions are stretched.
 */
internal fun validateInfillMask(
    mask: ByteArray,
    targetWidth: Int,
    targetHeight: Int,
    reference: ByteArray? = null
): RasterDimensions {
    val maskSize = parseRasterDimensions(mask)
        ?: throw IllegalArgumentException("inpaint mask must be a valid PNG or JPEG image")
    require(maskSize.width % 64 == 0 && maskSize.height % 64 == 0) {
        "inpaint mask ${maskSize.width}x${maskSize.height} must be 64-pixel aligned"
    }
    require(maskSize.width in 64..2048 && maskSize.height in 64..2048) {
        "inpaint mask ${maskSize.width}x${maskSize.height} is out of range"
    }
    require(targetWidth > 0 && targetHeight > 0) { "target size must be positive" }
    val canvasMismatch = aspectRatioMismatch(maskSize, RasterDimensions(targetWidth, targetHeight))
    require(canvasMismatch <= NOVELAI_MASK_ASPECT_TOLERANCE) {
        "inpaint mask ${maskSize.width}x${maskSize.height} does not match target aspect $targetWidth x $targetHeight"
    }
    if (reference != null) {
        val referenceSize = parseRasterDimensions(reference)
        if (referenceSize != null) {
            val referenceMismatch = aspectRatioMismatch(maskSize, referenceSize)
            require(referenceMismatch <= NOVELAI_MASK_ASPECT_TOLERANCE) {
                "inpaint mask ${maskSize.width}x${maskSize.height} does not match source aspect " +
                    "${referenceSize.width} x ${referenceSize.height}"
            }
        }
    }
    return maskSize
}

private fun readU16BigEndian(bytes: ByteArray, offset: Int): Int =
    ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)

private fun readU32BigEndian(bytes: ByteArray, offset: Int): Int =
    ((bytes[offset].toInt() and 0xFF) shl 24) or
        ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
        ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
        (bytes[offset + 3].toInt() and 0xFF)
