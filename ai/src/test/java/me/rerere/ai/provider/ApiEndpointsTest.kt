package me.rerere.ai.provider

import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ApiEndpointsTest {
    private val base = "https://api.example.com/v1"

    @Test fun `old provider JSON still uses its saved chat and response paths`() {
        val old = Json.decodeFromString<ProviderSetting.OpenAI>(
            """{"baseUrl":"$base","chatCompletionsPath":"/old-chat","responsesPath":"/old-responses"}"""
        )
        assertEquals("/old-chat", old.chatCompletionsPath)
        assertEquals("/old-responses", old.responsesPath)
        assertEquals(ApiEndpoints(), old.apiEndpoints)
    }

    @Test fun `routes and manual requests survive copy and serialization`() {
        val settings = ApiEndpoints(
            routes = mapOf(ApiOperation.EMBEDDINGS to ApiRoute("/vectors", ApiHttpMethod.PUT)),
            custom = listOf(CustomApiEndpoint("Search", "/catalog", ApiHttpMethod.GET)),
        )
        val provider: ProviderSetting = ProviderSetting.OpenAI(apiEndpoints = settings).copyProvider(name = "Renamed")
        assertEquals(settings, Json.decodeFromString<ProviderSetting>(Json.encodeToString(provider)).apiEndpoints)
    }

    @Test fun `method and path override retain provider headers and embedding payload`() {
        val provider = ProviderSetting.OpenAI(baseUrl = base, apiEndpoints = ApiEndpoints(
            routes = mapOf(ApiOperation.EMBEDDINGS to ApiRoute("/vectors?format=float", ApiHttpMethod.PUT)),
        ))
        val req = Request.Builder().url("$base/embeddings")
            .header("Authorization", "Bearer example")
            .post("""{"input":["synthetic"]}""".toRequestBody())
            .applyApiRoute(provider, ApiOperation.EMBEDDINGS).build()
        assertEquals("$base/vectors?format=float", req.url.toString())
        assertEquals("PUT", req.method)
        assertEquals("Bearer example", req.header("Authorization"))
        assertEquals("""{"input":["synthetic"]}""", Buffer().also { req.body!!.writeTo(it) }.readUtf8())
    }

    @Test fun `GET override does not expose body in URL or content type`() {
        val provider = ProviderSetting.OpenAI(baseUrl = base, apiEndpoints = ApiEndpoints(
            routes = mapOf(ApiOperation.CHAT to ApiRoute(method = ApiHttpMethod.GET)),
        ))
        val request = Request.Builder().url("$base/chat/custom").header("Content-Type", "application/json")
            .post("private message".toRequestBody()).applyApiRoute(provider, ApiOperation.CHAT).build()
        assertEquals("$base/chat/custom", request.url.toString())
        assertEquals("GET", request.method)
        assertNull(request.body)
        assertNull(request.header("Content-Type"))
    }

    @Test fun `stream-specific method keeps original body despite inherited GET`() {
        val provider = ProviderSetting.OpenAI(baseUrl = base, apiEndpoints = ApiEndpoints(
            routes = mapOf(
                ApiOperation.CHAT to ApiRoute("/chat/custom", ApiHttpMethod.GET),
                ApiOperation.STREAM_CHAT to ApiRoute(method = ApiHttpMethod.PATCH),
            ),
        ))
        val request = Request.Builder().url("$base/chat/completions?alt=sse").post("stream body".toRequestBody())
            .applyApiRoute(provider, ApiOperation.STREAM_CHAT, fallback = ApiOperation.CHAT).build()
        assertEquals("$base/chat/custom?alt=sse", request.url.toString())
        assertEquals("PATCH", request.method)
        assertEquals("stream body", Buffer().also { request.body!!.writeTo(it) }.readUtf8())
    }

    @Test fun `same origin only and Cloudflare account prefix is preserved`() {
        val root = "https://api.cloudflare.com/client/v4/accounts/0123456789abcdef0123456789abcdef/ai"
        val cloudflare = "$root/v1".toHttpUrl()
        assertEquals("$root/v1/embeddings", resolveApiEndpoint(cloudflare, "/embeddings").toString())
        assertEquals("$root/models/search", resolveApiEndpoint(cloudflare, "../models/search").toString())
        assertEquals("$root/models/search", resolveApiEndpoint(cloudflare, "$root/models/search").toString())
        listOf("https://other.example.com/api", "//other.example.com/api", "https://api.cloudflare.com:8443/api",
            "https://user@api.cloudflare.com/api", "http://api.cloudflare.com/api").forEach { url ->
            assertThrows(IllegalArgumentException::class.java) { resolveApiEndpoint(cloudflare, url) }
        }
    }
}
