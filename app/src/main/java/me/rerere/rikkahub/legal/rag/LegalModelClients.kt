package me.rerere.rikkahub.legal.rag

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.ApiOperation
import me.rerere.ai.provider.applyApiRoute
import me.rerere.ai.provider.providers.openai.isCloudflareWorkersAi
import me.rerere.ai.provider.providers.openai.isJinaEmbeddings
import me.rerere.ai.provider.providers.openai.isMapleEmbeddings
import me.rerere.ai.provider.providers.openai.jinaEmbeddingModelId
import me.rerere.ai.provider.providers.openai.openAiEmbeddingBaseUrl
import me.rerere.ai.provider.providers.openai.withOpenAiPath
import me.rerere.ai.util.mergeCustomHeaders
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.datastore.findProvider
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlin.uuid.Uuid

private val JSON_MEDIA = "application/json".toMediaType()
private val lenient = Json { ignoreUnknownKeys = true; isLenient = true }

class LegalModelException(message: String) : Exception(message)

/** A resolved (model, provider) pair for a retrieval slot. */
data class SlotModel(val model: Model, val provider: ProviderSetting) {
    val label: String get() = "${provider.name}/${model.modelId}"

    // Previous Jina requests used the default task, a different vector space.
    val embeddingIndexKey: String
        get() {
            val openAi = provider as? ProviderSetting.OpenAI ?: return label
            val jina = runCatching { openAiEmbeddingBaseUrl(openAi.baseUrl).isJinaEmbeddings() }.getOrDefault(false)
            return if (jina && jinaUsesRetrievalTask(jinaEmbeddingModelId(model.modelId.trim()))) {
                "$label (retrieval)"
            } else label
        }
}

fun Settings.resolveSlot(id: Uuid?): SlotModel? {
    val model = findModelById(id) ?: return null
    val provider = model.findProvider(providers) ?: return null
    return SlotModel(model, provider)
}

private fun firstKeyOrNull(raw: String): String? =
    raw.split(',', '\n').map { it.trim() }.firstOrNull { it.isNotEmpty() }

private fun firstKey(raw: String): String =
    firstKeyOrNull(raw) ?: throw LegalModelException("Provider has no API key configured")

private fun isNvidia(url: String) = url.contains("nvidia.com", ignoreCase = true)
private fun jinaUsesRetrievalTask(id: String) =
    id == "jina-embeddings-v3" || id == "jina-embeddings-v4" || id.startsWith("jina-embeddings-v5-")

private suspend fun OkHttpClient.postJson(url: String, body: JsonObject, build: Request.Builder.() -> Unit): JsonObject =
    withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).post(body.toString().toRequestBody(JSON_MEDIA)).apply(build).build()
        newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw LegalModelException("HTTP ${resp.code} from ${req.url.host}: ${text.take(400)}")
            }
            runCatching { lenient.parseToJsonElement(text).jsonObject }.getOrElse {
                throw LegalModelException("Expected a JSON response from ${req.url.host}; check the provider endpoint")
            }
        }
    }

enum class EmbedRole { DOCUMENT, QUERY }

/**
 * Embedding client for the user-selected embedding slot. Supports OpenAI-compatible
 * `/embeddings` (including Cloudflare Workers AI, Jina, NVIDIA NIM, and local servers)
 * and Google Gemini `batchEmbedContents`.
 */
class EmbeddingClient(private val http: OkHttpClient) {

    suspend fun embed(slot: SlotModel, texts: List<String>, role: EmbedRole): List<FloatArray> {
        if (texts.isEmpty()) return emptyList()
        return when (val p = slot.provider) {
            is ProviderSetting.OpenAI -> openAi(p, slot.model, texts, role)
            is ProviderSetting.Google -> {
                if (p.vertexAI) throw LegalModelException("Vertex AI embeddings are not supported; use an API-key Gemini provider")
                google(p, slot.model, texts, role)
            }
            else -> throw LegalModelException("Provider type ${p::class.simpleName} cannot serve embeddings. Choose an OpenAI-compatible, NVIDIA, or Gemini API-key provider.")
        }
    }

    private suspend fun openAi(p: ProviderSetting.OpenAI, model: Model, texts: List<String>, role: EmbedRole): List<FloatArray> {
        val base = try {
            openAiEmbeddingBaseUrl(p.baseUrl)
        } catch (_: IllegalArgumentException) {
            throw LegalModelException("Invalid embedding URL; enter an HTTP(S) API base URL or full /embeddings endpoint")
        }
        if (base.host == "api.cloudflare.com" && !base.isCloudflareWorkersAi()) {
            throw LegalModelException("Use https://api.cloudflare.com/client/v4/accounts/<account_id>/ai/v1 with your real 32-character Workers AI account ID")
        }
        val url = base.withOpenAiPath("embeddings")
        val modelId = model.modelId.trim().let { if (base.isJinaEmbeddings()) jinaEmbeddingModelId(it) else it }
        if (modelId.isBlank()) throw LegalModelException("Enter an embedding model ID")
        val body = buildJsonObject {
            put("model", modelId)
            put("input", buildJsonArray { texts.forEach { add(it) } })
            val inputType = if (role == EmbedRole.QUERY) "query" else "passage"
            when {
                base.isJinaEmbeddings() -> {
                    put("embedding_type", "float")
                    if (jinaUsesRetrievalTask(modelId)) put("task", "retrieval.$inputType")
                }
                base.isMapleEmbeddings() -> {
                    put("encoding_format", "float")
                    put("input_type", inputType)
                }
                base.isCloudflareWorkersAi() -> Unit // documented {model,input}; float output by default
                else -> {
                    put("encoding_format", "float")
                    if (base.host == "nvidia.com" || base.host.endsWith(".nvidia.com")) {
                        put("input_type", inputType)
                        put("truncate", "END")
                    }
                }
            }
        }
        val headers = p.mergeCustomHeaders(model.customHeaders)
        val key = firstKeyOrNull(p.apiKey)
        if ((base.isJinaEmbeddings() || base.isCloudflareWorkersAi()) &&
            key == null && headers["Authorization"].isNullOrBlank()
        ) {
            throw LegalModelException("No API token configured for ${base.host}")
        }
        val json = http.postJson(url.toString(), body) {
            headers(headers)
            if (base.isMapleEmbeddings()) removeHeader("Authorization")
            else if (key != null) header("Authorization", "Bearer $key")
            applyApiRoute(p, ApiOperation.EMBEDDINGS, modelId, base.toString())
        }
        val data = json["data"] as? JsonArray
            ?: throw LegalModelException("Embedding response from ${base.host} is missing `data`")
        val out = arrayOfNulls<FloatArray>(texts.size)
        data.forEachIndexed { i, el ->
            val o = el as? JsonObject ?: throw LegalModelException("Invalid embedding entry $i")
            val idx = if ("index" in o) (o["index"] as? JsonPrimitive)?.intOrNull else i
            if (idx == null || idx !in out.indices || out[idx] != null) {
                throw LegalModelException("Invalid or duplicate embedding index: $idx")
            }
            out[idx] = parseVector(o["embedding"] as? JsonArray, idx)
        }
        return validateDimensions(out.mapIndexed { i, v -> v ?: throw LegalModelException("Embedding missing for input $i") })
    }

    private suspend fun google(p: ProviderSetting.Google, model: Model, texts: List<String>, role: EmbedRole): List<FloatArray> {
        val id = model.modelId.removePrefix("models/")
        val url = p.baseUrl.trimEnd('/') + "/models/$id:batchEmbedContents"
        val body = buildJsonObject {
            put("requests", buildJsonArray {
                texts.forEach { t ->
                    add(buildJsonObject {
                        put("model", "models/$id")
                        put("content", buildJsonObject { put("parts", buildJsonArray { add(buildJsonObject { put("text", t) }) }) })
                        put("taskType", if (role == EmbedRole.QUERY) "RETRIEVAL_QUERY" else "RETRIEVAL_DOCUMENT")
                    })
                }
            })
        }
        val json = http.postJson(url, body) {
            headers(p.mergeCustomHeaders(model.customHeaders))
            header("x-goog-api-key", firstKey(p.apiKey))
            applyApiRoute(p, ApiOperation.EMBEDDINGS, id)
        }
        val arr = json["embeddings"] as? JsonArray ?: throw LegalModelException("Gemini response missing `embeddings`")
        if (arr.size != texts.size) throw LegalModelException("Expected ${texts.size} Gemini embeddings, received ${arr.size}")
        return validateDimensions(arr.mapIndexed { i, e -> parseVector((e as? JsonObject)?.get("values") as? JsonArray, i) })
    }

    private fun parseVector(vector: JsonArray?, index: Int): FloatArray {
        if (vector.isNullOrEmpty()) throw LegalModelException("Empty or missing embedding for input $index")
        val values = FloatArray(vector.size) { i ->
            (vector[i] as? JsonPrimitive)?.takeUnless { it.isString }?.floatOrNull
                ?.takeIf { it.isFinite() }
                ?: throw LegalModelException("Invalid number in embedding for input $index")
        }
        if (values.all { it == 0f }) throw LegalModelException("Zero vector for input $index")
        return values
    }

    private fun validateDimensions(vectors: List<FloatArray>): List<FloatArray> {
        if (vectors.any { it.size != vectors.first().size }) {
            throw LegalModelException("Provider returned embeddings with inconsistent dimensions")
        }
        return vectors
    }
}

/**
 * Reranker client. NVIDIA hosted retrieval (`ai.api.nvidia.com/v1/retrieval/.../reranking`),
 * self-hosted NIM (`/v1/ranking`), and the Cohere/Jina/vLLM style `/rerank` shape.
 */
class RerankClient(private val http: OkHttpClient) {

    /** Returns (index into [passages], score) sorted by descending relevance. */
    suspend fun rerank(slot: SlotModel, query: String, passages: List<String>, topN: Int): List<Pair<Int, Double>> {
        if (passages.isEmpty()) return emptyList()
        val p = slot.provider as? ProviderSetting.OpenAI
            ?: throw LegalModelException("Rerank models must come from an OpenAI-compatible or NVIDIA provider")
        val key = firstKey(p.apiKey)
        val headers = p.mergeCustomHeaders(slot.model.customHeaders)
        return if (isNvidia(p.baseUrl) || p.baseUrl.contains("/v1/ranking")) {
            nvidia(p, slot.model.modelId, key, headers, query, passages)
        } else {
            generic(p, slot.model.modelId, key, headers, query, passages, topN)
        }.take(topN)
    }

    private suspend fun nvidia(
        p: ProviderSetting.OpenAI, modelId: String, key: String, headers: okhttp3.Headers,
        query: String, passages: List<String>,
    ): List<Pair<Int, Double>> {
        val url = nvidiaRerankUrl(p.baseUrl, modelId)
        val body = buildJsonObject {
            put("model", modelId)
            put("query", buildJsonObject { put("text", query) })
            put("passages", buildJsonArray { passages.forEach { t -> add(buildJsonObject { put("text", t) }) } })
            put("truncate", "END")
        }
        val json = http.postJson(url, body) {
            headers(headers)
            header("Authorization", "Bearer $key")
            applyApiRoute(p, ApiOperation.RERANK, modelId)
        }
        val rankings = json["rankings"]?.jsonArray ?: throw LegalModelException("Rerank response missing `rankings`")
        return rankings.map { it.jsonObject["index"]!!.jsonPrimitive.int to it.jsonObject["logit"]!!.jsonPrimitive.double }
            .sortedByDescending { it.second }
    }

    private suspend fun generic(
        p: ProviderSetting.OpenAI, modelId: String, key: String, headers: okhttp3.Headers,
        query: String, passages: List<String>, topN: Int,
    ): List<Pair<Int, Double>> {
        val url = p.baseUrl.trimEnd('/') + "/rerank"
        val body = buildJsonObject {
            put("model", modelId)
            put("query", query)
            put("documents", buildJsonArray { passages.forEach { add(it) } })
            put("top_n", topN)
        }
        val json = http.postJson(url, body) {
            headers(headers)
            header("Authorization", "Bearer $key")
            applyApiRoute(p, ApiOperation.RERANK, modelId)
        }
        val results: JsonArray = (json["results"] ?: json["data"])?.jsonArray
            ?: throw LegalModelException("Rerank response missing `results`")
        return results.map {
            val o = it.jsonObject
            o["index"]!!.jsonPrimitive.int to (o["relevance_score"] ?: o["score"])!!.jsonPrimitive.double
        }.sortedByDescending { it.second }
    }

    companion object {
        /**
         * Hosted NVIDIA reranking lives on `ai.api.nvidia.com`, not the `integrate` chat host:
         * `nvidia/llama-3.2-nv-rerankqa-1b-v2` -> `/v1/retrieval/nvidia/llama-3_2-nv-rerankqa-1b-v2/reranking`.
         * The legacy mistral-4b-v3 endpoint is `/v1/retrieval/nvidia/reranking`. Self-hosted NIMs
         * expose `/v1/ranking`.
         */
        fun nvidiaRerankUrl(baseUrl: String, modelId: String): String {
            val base = baseUrl.trimEnd('/')
            if (!base.contains("api.nvidia.com")) {
                return if (base.endsWith("/ranking")) base else "$base/ranking"
            }
            if (modelId == "nvidia/nv-rerankqa-mistral-4b-v3") return "https://ai.api.nvidia.com/v1/retrieval/nvidia/reranking"
            return "https://ai.api.nvidia.com/v1/retrieval/${modelId.replace('.', '_')}/reranking"
        }
    }
}
