package me.rerere.ai.provider.providers.openai

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

private const val CLOUDFLARE_HOST = "api.cloudflare.com"
private val workersAiPath = Regex("/client/v4/accounts/[0-9a-fA-F]{32}/ai/v1")

/** Accept either an OpenAI-compatible base or a pasted /embeddings endpoint. */
fun openAiEmbeddingBaseUrl(rawUrl: String): HttpUrl {
    val url = rawUrl.trim().toHttpUrl()
    val path = url.encodedPath.trimEnd('/').removeSuffix("/embeddings").ifEmpty { "/" }
    return url.newBuilder().encodedPath(path).fragment(null).build()
}

fun HttpUrl.isCloudflareWorkersAi(): Boolean =
    host == CLOUDFLARE_HOST && workersAiPath.matches(encodedPath)

fun HttpUrl.isJinaEmbeddings(): Boolean =
    host == "api.jina.ai" && encodedPath == "/v1"

fun HttpUrl.isMapleEmbeddings(): Boolean =
    host == "polygon.mapleai.shop" && encodedPath == "/v1"

fun HttpUrl.withOpenAiPath(segment: String): HttpUrl =
    newBuilder().encodedPath("${encodedPath.trimEnd('/')}/$segment").build()

fun jinaEmbeddingModelId(id: String): String = id.removePrefix("jina-ai/")
