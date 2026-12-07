package com.mozhi.reader.core.media

/**
 * NovelAI 系模型即使经 OpenAI Images 兼容协议转发，也要求英文 Danbooru tags。
 * 方言由模型名决定，而不是由传输协议决定。
 */
fun isNovelAiDialectModel(model: String): Boolean =
    model.trim().startsWith("nai-diffusion-", ignoreCase = true)

fun ImageApiSettings.usesNovelAiDialect(): Boolean =
    provider == ImageApiProvider.NOVELAI || isNovelAiDialectModel(model)
