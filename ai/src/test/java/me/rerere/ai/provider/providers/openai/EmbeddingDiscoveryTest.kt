package me.rerere.ai.provider.providers.openai

import kotlinx.coroutines.runBlocking
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.ProviderSetting
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbeddingDiscoveryTest {
    @Test fun `Cloudflare offers known embedding models without a discovery request`() = runBlocking {
        val provider = OpenAIProvider(OkHttpClient.Builder().addInterceptor { error("Unexpected request") }.build())
        val models = provider.listModels(ProviderSetting.OpenAI(
            baseUrl = "https://api.cloudflare.com/client/v4/accounts/${"a".repeat(32)}/ai/v1/embeddings",
        ))
        assertTrue(models.any { it.modelId == "@cf/baai/bge-large-en-v1.5" })
        assertTrue(models.all { it.type == ModelType.EMBEDDING })
    }

    @Test fun `Jina catalog uses GET models not GET embeddings and omits rerank-only ColBERT`() = runBlocking {
        val provider = OpenAIProvider(OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("GET", request.method)
            assertEquals("https://api.jina.ai/v1/models", request.url.toString())
            assertNull(request.header("Authorization"))
            Response.Builder().request(request).code(200).message("OK").protocol(Protocol.HTTP_1_1)
                .body("""{"data":[
                    {"id":"jina-ai/jina-clip-v2","output_modalities":["embeddings"]},
                    {"id":"jina-ai/jina-colbert-v2","output_modalities":["embeddings"]}
                ]}""".toResponseBody())
                .build()
        }.build())
        val model = provider.listModels(ProviderSetting.OpenAI(baseUrl = "https://api.jina.ai/v1/embeddings")).single()
        assertEquals("jina-clip-v2", model.modelId)
        assertEquals(ModelType.EMBEDDING, model.type)
    }
}
