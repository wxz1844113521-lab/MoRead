package com.mozhi.reader.core.media

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Provider capability is independent of the user's NSFW routing allowlist. */
internal fun isKnownSfwImageEndpoint(baseUrl: String): Boolean =
    baseUrl.trim().toHttpUrlOrNull()?.host?.trimEnd('.') in setOf(
        "ai01.teleapi.top",
        "imageic-online-free.rros.de5.net",
        "mengmaai.pro"
    )

val ImageApiSettings.isSfwOnly: Boolean
    get() = sfwOnly || isKnownSfwImageEndpoint(baseUrl)

val ImageProviderProfile.isSfwOnly: Boolean
    get() = sfwOnly || isKnownSfwImageEndpoint(baseUrl)
