package me.rerere.rikkahub.legal.rag

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.ApiEndpoints
import me.rerere.ai.provider.ApiHttpMethod
import me.rerere.ai.provider.ApiOperation
import me.rerere.ai.provider.ApiRoute
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbeddingClientTest {
    private val cloudflare = "https://api.cloudflare.com/client/v4/accounts/${"a".repeat(32)}/ai/v1"
    private val jina = "https://api.jina.ai/v1"
    private val maple = "https://polygon.mapleai.shop/v1"
    private val vector = """{"data":[{"index":0,"embedding":[0.25,0.5]}]}"""

    @Test fun `Cloudflare posts to the same endpoint for base and full URLs`() {
        for (url in listOf(cloudflare, "$cloudflare/embeddings/", " $cloudflare/embeddings?test=1 ")) {
            val client = stub { request ->
                assertEquals("POST", request.method)
                assertEquals("$cloudflare/embeddings", request.url.toString().substringBefore('?'))
                assertEquals("Bearer test-token", request.header("Authorization"))
                val body = request.bodyJson()
                assertEquals(setOf("model", "input"), body.keys)
                assertEquals("@cf/baai/bge-large-en-v1.5", body.getValue("model").jsonPrimitive.content)
                assertEquals("hello", body.getValue("input").jsonArray.single().jsonPrimitive.content)
                200 to vector
            }
            val result = runBlocking {
                client.embed(slot(url, "@cf/baai/bge-large-en-v1.5"), listOf("hello"), EmbedRole.QUERY)
            }
            assertArrayEquals(floatArrayOf(0.25f, 0.5f), result.single(), 0f)
        }
    }

    @Test fun `Cloudflare rejects a placeholder account ID before making a request`() {
        val client = stub { error("Unexpected request") }
        val error = assertThrows(LegalModelException::class.java) {
            runBlocking {
                client.embed(slot(cloudflare.replace("a".repeat(32), "{account_id}")), listOf("hi"), EmbedRole.QUERY)
            }
        }
        assertTrue(error.message.orEmpty().contains("account ID"))
    }

    @Test fun `custom embedding route and method are used by the legal client`() {
        val client = stub { request ->
            assertEquals("PATCH", request.method)
            assertEquals("https://example.com/v1/custom/vectors?format=float", request.url.toString())
            assertEquals("Bearer test-token", request.header("Authorization"))
            assertEquals("synthetic input", request.bodyJson().getValue("input").jsonArray.single().jsonPrimitive.content)
            200 to vector
        }
        val original = slot("https://example.com/v1")
        val provider = (original.provider as ProviderSetting.OpenAI).copy(apiEndpoints = ApiEndpoints(
            routes = mapOf(ApiOperation.EMBEDDINGS to ApiRoute("/custom/vectors?format=float", ApiHttpMethod.PATCH)),
        ))
        val result = runBlocking {
            client.embed(original.copy(provider = provider), listOf("synthetic input"), EmbedRole.QUERY)
        }
        assertArrayEquals(floatArrayOf(0.25f, 0.5f), result.single(), 0f)
    }

    @Test fun `Jina uses inference model name and separate passage and query tasks`() {
        for ((role, task) in listOf(EmbedRole.DOCUMENT to "retrieval.passage", EmbedRole.QUERY to "retrieval.query")) {
            val client = stub { request ->
                assertEquals("POST", request.method)
                assertEquals("$jina/embeddings", request.url.toString())
                assertEquals("Bearer test-token", request.header("Authorization"))
                val body = request.bodyJson()
                assertEquals("jina-embeddings-v5-text-small", body.getValue("model").jsonPrimitive.content)
                assertEquals(task, body.getValue("task").jsonPrimitive.content)
                assertEquals("float", body.getValue("embedding_type").jsonPrimitive.content)
                assertNull(body["encoding_format"])
                200 to vector
            }
            runBlocking {
                client.embed(slot("$jina/embeddings", "jina-ai/jina-embeddings-v5-text-small"), listOf("hi"), role)
            }
        }
    }

    @Test fun `Maple sends input without auth and surfaces HTTP 410`() {
        val client = stub { request ->
            assertEquals("$maple/embeddings", request.url.toString())
            assertNull(request.header("Authorization"))
            assertEquals("passage", request.bodyJson().getValue("input_type").jsonPrimitive.content)
            410 to """{"detail":"Model reached its end of life"}"""
        }
        val error = assertThrows(LegalModelException::class.java) {
            runBlocking { client.embed(slot("$maple/embeddings"), listOf("hi"), EmbedRole.DOCUMENT) }
        }
        assertTrue(error.message.orEmpty().contains("HTTP 410"))
        assertTrue(error.message.orEmpty().contains("end of life"))
    }

    @Test fun `unauthenticated local requests reorder embeddings using response indices`() {
        val client = stub { request ->
            assertNull(request.header("Authorization"))
            200 to """{"data":[{"index":1,"embedding":[2]},{"index":0,"embedding":[1]}]}"""
        }
        val values = runBlocking {
            client.embed(slot("http://localhost:8080/v1", token = ""), listOf("one", "two"), EmbedRole.DOCUMENT)
        }
        assertEquals(listOf(1f, 2f), values.map { it.single() })
    }

    @Test fun `successful HTTP responses with unusable vectors fail`() {
        for (body in listOf(
            """{"data":[]}""",
            """{"data":[{"index":4,"embedding":[0.5]}]}""",
            """{"data":[{"index":0,"embedding":[0.5]},{"index":0,"embedding":[0.7]}]}""",
            """{"data":[{"index":0,"embedding":[]}]}""",
            """{"data":[{"index":0,"embedding":[0]}]}""",
            """{"data":[{"index":0,"embedding":[1e50]}]}""",
            "<html>Not an API response</html>",
        )) {
            val client = stub { 200 to body }
            assertThrows(LegalModelException::class.java) {
                runBlocking { client.embed(slot(jina), listOf("hi"), EmbedRole.QUERY) }
            }
        }
    }

    private fun slot(url: String, modelId: String = "test-embedding", token: String = "test-token") =
        SlotModel(Model(modelId = modelId, type = ModelType.EMBEDDING), ProviderSetting.OpenAI(baseUrl = url, apiKey = token))

    private fun Request.bodyJson() = Buffer().let { buffer ->
        body!!.writeTo(buffer)
        Json.parseToJsonElement(buffer.readUtf8()).jsonObject
    }

    private fun stub(result: (Request) -> Pair<Int, String>): EmbeddingClient =
        EmbeddingClient(OkHttpClient.Builder().addInterceptor { chain ->
            val (code, body) = result(chain.request())
            Response.Builder()
                .request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("Test")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }.build())
}
