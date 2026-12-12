package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.ImageReferenceInput
import com.mozhi.reader.ai.client.ImageRequest
import com.mozhi.reader.ai.client.ImageClientSupport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Reads a one-shot input without importing it into the user's persistent reference library. */
private suspend fun readEditImage(path: String) = withContext(Dispatchers.IO) {
        val file = File(path)
        require(file.isFile && file.length() in 1..30L * 1024 * 1024) { "原图不存在或超过 30 MB" }
        val bytes = file.inputStream().use(ImageClientSupport::readLimited)
        require(bytes.size in 1..30 * 1024 * 1024) { "原图不存在或超过 30 MB" }
        require(ImageClientSupport.looksLikeImage(bytes)) { "原图不是可识别的图片" }
        bytes to when (file.extension.lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            else -> "image/png"
        }
}

internal fun editFingerprint(bytes: ByteArray): String = java.security.MessageDigest.getInstance("SHA-256")
    .digest(bytes).joinToString("") { "%02x".format(it) }

internal suspend fun editSourceVersion(path: String): String = editFingerprint(readEditImage(path).first)

internal suspend fun ImageRequest.withEditImage(path: String, advice: String,
    tags: Boolean, expectedVersion: String? = null, reviseTags: suspend (String, String) -> String): ImageRequest {
    val (bytes, mediaType) = readEditImage(path)
    require(expectedVersion == null || expectedVersion == editFingerprint(bytes)) { "原图内容已变化，请重新选择原图" }
    val editedPrompt = resolveImageEditPrompt(prompt, advice, tags, reviseTags)
    return copy(prompt = editedPrompt, imageToImage = true, references = listOf(ImageReferenceInput(
        ReferenceSpec("one-shot-image-edit", ReferenceKind.STYLE), bytes, mediaType
    )))
}

internal suspend fun resolveImageEditPrompt(prompt: String, advice: String, tags: Boolean,
    reviseTags: suspend (String, String) -> String): String {
    val cleanAdvice = advice.trim().take(2_000)
    return when {
        cleanAdvice.isEmpty() -> prompt
        tags -> reviseTags(prompt, cleanAdvice)
        else -> "$prompt\nRequested changes: $cleanAdvice"
    }
}
