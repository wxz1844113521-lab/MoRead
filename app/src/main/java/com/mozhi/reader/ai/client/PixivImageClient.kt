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
    private val detailUrlCache: PixivDetailUrlCache = PixivDetailUrlCache.shared,
    private val proxyCookieSync: PixivProxyCookieSync = PixivProxyCookieSync.shared,
    private val random: Random = Random.Default
) : ImageGenerationClient {

    private val cleanPhpSessId: String = PixivCompanionSettings.sanitizePhpSessId(phpSessId)

    private val transport = PixivApiTransport(
        proxyBaseUrl = proxyBaseUrl,
        phpSessId = cleanPhpSessId,
        httpClient = httpClient,
        detailUrlCache = detailUrlCache,
        proxyCookieSync = proxyCookieSync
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

        // NSFW 红线分模式处理，绝不静默降级为全年龄图：
        // - 直连模式：本地无 PHPSESSID 立即拦截；
        // - 代理模式：本地无 PHPSESSID 时校验代理端 /account 是否已登录。
        if (planned.effectiveMode == PixivRatingMode.R18 && cleanPhpSessId.isBlank()) {
            if (!transport.isProxyMode) {
                throw AiClientException.Unsupported(R18_LOGIN_REQUIRED_MESSAGE)
            }
            val account = transport.checkConnection()
            if (!account.ok || !account.loggedIn) {
                throw AiClientException.Unsupported(R18_LOGIN_REQUIRED_MESSAGE)
            }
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
            val filtered = fetchFilteredCandidates(planned)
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
                val imageUrl = transport.resolveBestImageUrl(current)
                return transport.downloadImage(imageUrl)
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

    private suspend fun fetchFilteredCandidates(planned: PixivPlannedQuery): List<PixivIllustItem> {
        suspend fun attempt(
            attemptSettings: PixivCompanionSettings,
            attemptQuery: PixivPlannedQuery
        ): List<PixivIllustItem> {
            val rawItems = transport.fetchCandidates(attemptSettings, attemptQuery)
            // 始终用原始 settings 执行黑名单/AI/漫画/动图/空镜过滤，严禁放宽红线。
            return PixivPoolProcessor.filterItems(rawItems, settings, attemptQuery.shotKind)
        }

        val initial = attempt(settings, planned)
        if (initial.isNotEmpty() || settings.fetchMode != PixivFetchMode.TAG_SEARCH) {
            return initial
        }

        val noQualitySettings = settings.copy(qualityBoost = false)
        if (settings.qualityBoost) {
            currentCoroutineContext().ensureActive()
            val step1 = attempt(noQualitySettings, planned)
            if (step1.isNotEmpty()) return step1
        }

        // 第 2 步放宽：精简为核心单 Tag（R-18 保留 R-18 + 1 个核心 Tag），配合无精品门槛重试。
        val relaxedQuery = PixivTagQueryPlanner.relaxToPrimaryTag(planned, noQualitySettings)
            ?: return emptyList()
        currentCoroutineContext().ensureActive()
        return attempt(noQualitySettings, relaxedQuery)
    }

    internal fun buildPoolCacheKey(planned: PixivPlannedQuery): String {
        val clean = settings.normalized()
        val authFlag = if (cleanPhpSessId.isNotBlank()) "auth1" else "auth0"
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
