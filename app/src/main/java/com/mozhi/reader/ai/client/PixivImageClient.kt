package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ModelFamily
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.PixivCompanionSettings
import com.mozhi.reader.core.media.PixivFetchMode
import com.mozhi.reader.core.media.PixivRatingMode
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient

/**
 * Pixiv 伴读配图原生客户端（Phase 1 MVP）：
 * - 接入 MoRead 现有 `ImageGenerationClient` / 渠道路由体系，直接复用边读边画、划线直出、重画、VN 复用。
 * - 默认直连 Pixiv Web Ajax API；填写 `proxyBaseUrl` 后切换为 `proxy-pixiv` 代理模式。
 * - 同条件结果打乱缓存至内存候选池，触发「重画」时直接切到下一张（去重循环，零等待换图）。
 * - **NSFW 红线**：处于 R-18 模式（含亲密镜头开启 `cgForceR18`）且未配置有效 `PHPSESSID` 时，
 *   立即抛出明确错误，严禁静默降级为全年龄图。
 */
class PixivImageClient internal constructor(
    private val proxyBaseUrl: String,
    private val phpSessId: String,
    private val settings: PixivCompanionSettings,
    httpClient: OkHttpClient,
    private val poolCache: PixivPoolCache = PixivPoolCache.shared,
    private val random: Random = Random.Default
) : ImageGenerationClient {

    private val transport = PixivApiTransport(
        proxyBaseUrl = proxyBaseUrl,
        phpSessId = phpSessId,
        httpClient = httpClient
    )

    override val capabilities: ImageCapabilities = ImageCapabilities(
        maxReferences = 0,
        maxCharacterReferences = 0,
        maxCharacters = Int.MAX_VALUE,
        perCharacterPrompt = false,
        seed = false,
        vibe = false,
        tags = true,
        multilingual = true,
        imageToImage = false,
        modelFamily = ModelFamily.GENERIC_TAGS
    )

    override suspend fun generateImages(
        prompt: String,
        count: Int,
        size: String?
    ): List<GeneratedImage> = generateImages(ImageRequest(prompt = prompt, count = count, size = size))

    override suspend fun generateImages(request: ImageRequest): List<GeneratedImage> {
        require(request.count in 1..4)
        val planned = PixivTagQueryPlanner.plan(
            prompt = request.prompt,
            settings = settings,
            purpose = request.purpose,
            nsfw = request.nsfw,
            sourceText = request.sourceText
        )

        // NSFW 红线：R-18 未配置有效 PHPSESSID 时必须显式报错，绝不静默降级为全年龄。
        if (planned.effectiveMode == PixivRatingMode.R18 && phpSessId.isBlank()) {
            throw AiClientException.Unsupported(R18_LOGIN_REQUIRED_MESSAGE)
        }

        val cacheKey = buildPoolCacheKey(planned)
        val results = mutableListOf<GeneratedImage>()
        val pickedIdsThisCall = mutableSetOf<String>()
        for (i in 0 until request.count) {
            currentCoroutineContext().ensureActive()
            val bytes = fetchAndDownloadCandidate(cacheKey, planned, pickedIdsThisCall)
            results += GeneratedImage(
                bytes = bytes,
                url = null,
                mediaType = ImageClientSupport.sniffMediaType(bytes)
            )
        }
        return results
    }

    override suspend fun materializeImage(image: GeneratedImage): ByteArray =
        image.bytes?.takeIf(ByteArray::isNotEmpty) ?: throw AiClientException.Empty()

    suspend fun checkConnection(): PixivConnectionCheckResult = transport.checkConnection()

    private suspend fun fetchAndDownloadCandidate(
        cacheKey: String,
        planned: PixivPlannedQuery,
        pickedIdsThisCall: MutableSet<String>
    ): ByteArray {
        val firstCandidate = poolCache.next(cacheKey, pickedIdsThisCall) ?: run {
            val rawItems = transport.fetchCandidates(settings, planned)
            val filtered = PixivPoolProcessor.filterItems(rawItems, settings, planned.shotKind)
            if (filtered.isEmpty()) {
                throw AiClientException.Empty()
            }
            val shuffled = PixivPoolProcessor.sortAndShufflePool(filtered, planned.shotKind, random)
            poolCache.storeAndTakeFirst(cacheKey, shuffled)
                ?: throw AiClientException.Empty()
        }

        var current: PixivIllustItem? = firstCandidate
        var lastError: Throwable? = null
        val tried = mutableSetOf<String>()
        val maxDownloadAttempts = 3
        var attempts = 0
        while (current != null && attempts < maxDownloadAttempts) {
            currentCoroutineContext().ensureActive()
            tried += current.id
            pickedIdsThisCall += current.id
            attempts++
            try {
                return transport.downloadImage(current.bestImageUrl())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                lastError = error
                current = poolCache.next(cacheKey, tried + pickedIdsThisCall)
                    ?.takeIf { it.id !in tried }
            }
        }
        throw lastError ?: AiClientException.Empty()
    }

    internal fun buildPoolCacheKey(planned: PixivPlannedQuery): String {
        val clean = settings.normalized()
        val authFlag = if (phpSessId.isNotBlank()) "auth1" else "auth0"
        val proxyPart = transport.proxyBase.ifBlank { "direct" }
        val base = listOf(
            proxyPart,
            authFlag,
            clean.fetchMode.name,
            planned.effectiveMode.wireValue,
            clean.order.wireValue,
            if (clean.qualityBoost) clean.qualityThreshold else "no_q",
            clean.aiFilter.wireValue,
            if (clean.hideManga) "nm" else "m",
            if (clean.hideUgoira) "nu" else "u",
            planned.shotKind.name,
            clean.blockedTagSet().sorted().joinToString(",")
        )
        val tagPart = when (clean.fetchMode) {
            PixivFetchMode.BOOKMARKS, PixivFetchMode.DISCOVERY -> ""
            PixivFetchMode.TAG_SEARCH, PixivFetchMode.FOLLOWED_ARTISTS -> planned.searchWord
        }
        return (base + tagPart).joinToString("|")
    }

    companion object {
        const val R18_LOGIN_REQUIRED_MESSAGE =
            "当前镜头需要 R-18 权限，但尚未配置有效的 Pixiv PHPSESSID；已阻止请求且未降级为全年龄图。" +
                "请在生图设置 → Pixiv 伴读中填入 PHPSESSID，或关闭强制 R-18 后重试。"

        internal fun resolveForFactory(
            config: ImageApiSettings,
            phpSessId: String,
            pixivSettings: PixivCompanionSettings,
            httpClient: OkHttpClient
        ): ResolvedImageGeneration {
            val modeLabel = if (config.baseUrl.isBlank()) "直连" else "代理"
            return ResolvedImageGeneration(
                client = PixivImageClient(
                    proxyBaseUrl = config.baseUrl,
                    phpSessId = phpSessId,
                    settings = pixivSettings,
                    httpClient = httpClient
                ),
                label = "Pixiv $modeLabel",
                billingSummary = "Pixiv 伴读（$modeLabel · ${pixivSettings.mode.wireValue}）",
                presetId = config.activePresetId,
                settings = config
            )
        }
    }
}
