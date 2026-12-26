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
        pixivTagSearch = true,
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
        val normalizedSettings = settings.normalized()
        val tried = HashSet<String>()
        suspend fun attempt(
            attemptSettings: PixivCompanionSettings,
            attemptQuery: PixivPlannedQuery
        ): List<PixivIllustItem> {
            val sig = "${attemptSettings.qualityBoost}|" +
                "${if (attemptSettings.qualityBoost) attemptSettings.qualityThreshold else ""}|" +
                attemptQuery.searchWord
            if (!tried.add(sig)) return emptyList()
            currentCoroutineContext().ensureActive()
            val rawItems = transport.fetchCandidates(attemptSettings, attemptQuery)
            // 始终用原始 settings 执行黑名单/AI/漫画/动图/空镜过滤，严禁放宽红线。
            return PixivPoolProcessor.filterItems(rawItems, normalizedSettings, attemptQuery.shotKind)
        }

        // 0) 原始查询：完整 coreTags（1~3 个）+ 当前设定的 qualityThreshold。
        val initial = attempt(normalizedSettings, planned)
        if (initial.isNotEmpty() || normalizedSettings.fetchMode != PixivFetchMode.TAG_SEARCH) {
            return initial
        }

        // 1) 第 1 步放宽（降档精品门槛，保画质）：高于 500users入り 时先降到 500users入り，不直接撤门槛。
        val quality500Settings = normalizedSettings.copy(
            qualityBoost = true,
            qualityThreshold = PixivCompanionSettings.MIN_QUALITY_THRESHOLD
        )
        val tagRelaxSettings = if (normalizedSettings.qualityBoost) quality500Settings else normalizedSettings
        if (normalizedSettings.qualityBoost && normalizedSettings.isQualityThresholdAboveMin()) {
            val step1 = attempt(quality500Settings, planned)
            if (step1.isNotEmpty()) return step1
        }

        // 2) 第 2 步放宽（精简标签 + 保留精品门槛）：超过 2 个标签时先精简为 2 个（R-18 为 R-18 + 1 个核心词）。
        val twoTagQuery = if (planned.coreTags.size > 2) {
            val targetNonR18 = if (planned.effectiveMode == PixivRatingMode.R18) 1 else 2
            PixivTagQueryPlanner.relaxCoreTags(planned, tagRelaxSettings, targetNonR18Count = targetNonR18)
        } else null
        if (twoTagQuery != null) {
            val step2 = attempt(tagRelaxSettings, twoTagQuery)
            if (step2.isNotEmpty()) return step2
        }

        // 3) 第 3 步放宽（核心单标签 + 保留精品门槛）：精简为 1 个核心标签（R-18 为 R-18 + 1 个核心标签）。
        val primaryQuery = PixivTagQueryPlanner.relaxToPrimaryTag(planned, tagRelaxSettings)
        if (primaryQuery != null) {
            val step3 = attempt(tagRelaxSettings, primaryQuery)
            if (step3.isNotEmpty()) return step3
        }

        // 4) 第 4 步最终兜底（仅前几步全为空时才撤掉精品门槛）：核心 1~2 个标签 + qualityBoost = false。
        if (normalizedSettings.qualityBoost) {
            val noQualitySettings = normalizedSettings.copy(qualityBoost = false)
            val finalQuery = primaryQuery ?: twoTagQuery ?: planned
            val step4 = attempt(noQualitySettings, finalQuery)
            if (step4.isNotEmpty()) return step4
        }
        return emptyList()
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
