package com.mozhi.reader.ai.provider

import com.mozhi.reader.ai.client.AiJson
import com.mozhi.reader.R
import com.mozhi.reader.core.i18n.UiText
import com.mozhi.reader.core.database.entity.AiModelType
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.AiProviderType
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import java.io.IOException
import java.net.URI
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** Reads catalogs only. It never probes a model by submitting a generation. */
class ImageModelCatalogFetcher @Inject constructor(
    private val catalog: ModelCatalogFetcher,
    private val client: OkHttpClient
) {
    suspend fun fetch(settings: ImageApiSettings, key: String?): ModelCatalogResult {
        if (settings.provider == ImageApiProvider.NOVELAI || settings.provider == ImageApiProvider.COMFYUI ||
            settings.provider == ImageApiProvider.PIXIV
        ) {
            val (fallbackMsg, resId) = when (settings.provider) {
                ImageApiProvider.NOVELAI -> "NovelAI 不提供模型目录，请按服务商文档手动填写模型" to R.string.image_model_novelai_manual
                ImageApiProvider.PIXIV -> "Pixiv 伴读无需填写模型名称" to R.string.pixiv_model_catalog_none
                else -> "ComfyUI 的模型由工作流指定，请在工作流中选择模型" to R.string.image_model_comfy_workflow
            }
            return ModelCatalogResult.Failure(fallbackMsg, UiText.of(resId))
        }
        val base = try { catalogBaseUrl(settings) } catch (_: IllegalArgumentException) {
            return ModelCatalogResult.Failure("Base URL 格式不正确", UiText.of(R.string.image_model_url_invalid))
        }
        if (settings.provider == ImageApiProvider.SD_WEBUI) return fetchCheckpoints(base, key)
        val provider = AiProviderEntity(
            name = "image-catalog", baseUrl = base, apiKeyAlias = settings.apiKeyAlias,
            type = AiProviderType.IMAGE, createdAt = 0,
            apiFormat = if (settings.provider == ImageApiProvider.GEMINI) "GEMINI" else "OPENAI"
        )
        return when (val result = catalog.fetch(provider, key)) {
            is ModelCatalogResult.Failure -> result
            is ModelCatalogResult.Success -> ModelCatalogResult.Success(
                // Relays often omit capabilities or use custom names; keep every candidate available.
                result.models.distinctBy { it.modelName }.sortedWith(
                    compareBy<CatalogModel> { it.type != AiModelType.IMAGE }.thenBy { it.modelName }
                )
            )
        }
    }

    private suspend fun fetchCheckpoints(base: String, key: String?): ModelCatalogResult = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder().url("$base/sdapi/v1/sd-models")
                .header("Accept", "application/json")
                .apply { key?.takeIf(String::isNotBlank)?.let { header("Authorization", "Bearer $it") } }
                .get().build()
            client.newCall(request).readCatalogResponse { response ->
                if (!response.isSuccessful) return@readCatalogResponse ModelCatalogResult.Failure("拉取失败（HTTP ${response.code}）", UiText.of(R.string.image_model_http_error, response.code))
                val entries = runCatching { AiJson.parseToJsonElement(response.body.string()) as? JsonArray }.getOrNull()
                val names = entries.orEmpty().mapNotNull { entry ->
                    (entry as? JsonObject)?.let { obj ->
                        listOf("title", "model_name").firstNotNullOfOrNull { field ->
                            runCatching { obj[field]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) }.getOrNull()
                        }
                    }
                }.distinct().sorted()
                if (names.isEmpty()) ModelCatalogResult.Failure("响应无法解析或没有模型", UiText.of(R.string.image_model_empty_response))
                else ModelCatalogResult.Success(names.map { CatalogModel(it, AiModelType.IMAGE) })
            }
        } catch (_: IOException) {
            ModelCatalogResult.Failure("网络不可用或服务地址无法访问", UiText.of(R.string.image_model_network_error))
        } catch (_: IllegalArgumentException) {
            ModelCatalogResult.Failure("Base URL 格式不正确", UiText.of(R.string.image_model_url_invalid))
        }
    }
}

/** Complete generation URLs keep their relay prefix when converted to a catalog URL. */
internal fun catalogBaseUrl(settings: ImageApiSettings): String {
    val uri = runCatching { URI(settings.baseUrl.trim()) }.getOrNull()
        ?: throw IllegalArgumentException()
    require(uri.scheme in listOf("http", "https") && !uri.host.isNullOrBlank() && uri.userInfo == null)
    var path = uri.path.orEmpty().trimEnd('/')
    val suffixes = listOf("/images/generations", "/chat/completions", "/models", "/sdapi/v1/txt2img", "/sdapi/v1/sd-models")
    suffixes.firstOrNull { path.endsWith(it) }?.let { path = path.removeSuffix(it) }
    if (settings.provider == ImageApiProvider.GEMINI) path = path.substringBefore("/models/")
    if (path.isEmpty() && settings.provider != ImageApiProvider.SD_WEBUI) path = "/v1"
    return URI(uri.scheme, null, uri.host, uri.port, path, null, null).toASCIIString().trimEnd('/')
}
