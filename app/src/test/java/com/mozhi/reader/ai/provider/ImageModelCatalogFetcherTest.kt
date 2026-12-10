package com.mozhi.reader.ai.provider

import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class ImageModelCatalogFetcherTest {
    @Test fun completeImageEndpointPreservesRelayPrefixAndCustomModels() = runBlocking {
        val fetcher = fetcher { chain ->
            assertEquals("/draw/api/v1/models", chain.request().url.encodedPath)
            assertEquals("Bearer test-key", chain.request().header("Authorization"))
            reply(chain, """{"data":[{"id":"custom-painter"},{"id":"gpt-image-1"},{"id":"gpt-image-1"}]}""")
        }
        val result = fetcher.fetch(settings("https://relay.test/draw/api/v1/images/generations"), "test-key")
        assertEquals(listOf("gpt-image-1", "custom-painter"), (result as ModelCatalogResult.Success).models.map { it.modelName })
    }

    @Test fun chatAndRootUrlsUseExpectedCatalogRoutes() {
        assertEquals("https://relay.test/v1", catalogBaseUrl(settings("https://relay.test")))
        assertEquals("https://relay.test/proxy/v1", catalogBaseUrl(settings("https://relay.test/proxy/v1/chat/completions/")))
        assertEquals("https://relay.test/proxy/v1", catalogBaseUrl(settings("https://relay.test/proxy/v1/models?ignored=true")))
    }

    @Test fun geminiUsesNativeAuthenticationAndRemovesFullModelEndpoint() = runBlocking {
        val fetcher = fetcher { chain ->
            assertEquals("/v1beta/models", chain.request().url.encodedPath)
            assertEquals("test-key", chain.request().header("x-goog-api-key"))
            reply(chain, """{"models":[{"name":"models/gemini-image"}]}""")
        }
        val result = fetcher.fetch(settings("https://relay.test/v1beta/models/gemini-image:generateContent", ImageApiProvider.GEMINI), "test-key")
        assertEquals("gemini-image", (result as ModelCatalogResult.Success).models.single().modelName)
    }

    @Test fun webUiAllowsNoKeyAndReturnsCheckpointTitle() = runBlocking {
        val fetcher = fetcher { chain ->
            assertEquals("/sdapi/v1/sd-models", chain.request().url.encodedPath)
            assertNull(chain.request().header("Authorization"))
            reply(chain, """[{"title":"painter.safetensors [123]","model_name":"painter"},{"model_name":"second"}]""")
        }
        val result = fetcher.fetch(settings("http://localhost:7860/sdapi/v1/txt2img", ImageApiProvider.SD_WEBUI), null)
        assertEquals(listOf("painter.safetensors [123]", "second"), (result as ModelCatalogResult.Success).models.map { it.modelName })
    }

    @Test fun unsupportedProvidersAndMissingKeyNeverCallNetwork() = runBlocking {
        val fetcher = fetcher { error("Network must not be called") }
        for (provider in listOf(ImageApiProvider.NOVELAI, ImageApiProvider.COMFYUI)) {
            assertTrue(fetcher.fetch(settings("https://relay.test", provider), "test-key") is ModelCatalogResult.Failure)
        }
        assertTrue(fetcher.fetch(settings("https://relay.test"), null) is ModelCatalogResult.Failure)
    }

    @Test fun invalidUrlsDoNotSendCredentials() = runBlocking {
        val fetcher = fetcher { error("Network must not be called") }
        for (url in listOf("", "bad url", "file:///tmp/models", "https://name:test-password@relay.test/v1")) {
            assertTrue(fetcher.fetch(settings(url), "test-key") is ModelCatalogResult.Failure)
        }
    }

    @Test fun httpFailureDoesNotExposeResponseOrKey() = runBlocking {
        val result = fetcher { reply(it, "test-key upstream failure", 403) }.fetch(settings("https://relay.test"), "test-key")
        assertEquals("拉取失败（HTTP 403）", (result as ModelCatalogResult.Failure).message)
    }

    @Test fun emptyOrMalformedResponsesReportFailure() = runBlocking {
        for (body in listOf("{}", "[]", "not json")) {
            assertTrue(fetcher { reply(it, body) }.fetch(settings("https://relay.test"), "test-key") is ModelCatalogResult.Failure)
            assertTrue(fetcher { reply(it, body) }.fetch(settings("https://relay.test", ImageApiProvider.SD_WEBUI), null) is ModelCatalogResult.Failure)
        }
    }

    private fun settings(url: String, provider: ImageApiProvider = ImageApiProvider.OPENAI_IMAGES) = ImageApiSettings(baseUrl = url, provider = provider)
    private fun fetcher(handler: (Interceptor.Chain) -> Response): ImageModelCatalogFetcher {
        val client = OkHttpClient.Builder().addInterceptor(Interceptor(handler)).build()
        return ImageModelCatalogFetcher(ModelCatalogFetcher(client), client)
    }
    private fun reply(chain: Interceptor.Chain, body: String, code: Int = 200) = Response.Builder()
        .request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("test")
        .body(body.toResponseBody("application/json".toMediaType())).build()
}
