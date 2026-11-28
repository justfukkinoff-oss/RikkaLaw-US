package me.rerere.ai.provider

import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
enum class ApiOperation(val label: String) {
    MODELS("Model list"), CHAT("Chat"), STREAM_CHAT("Streaming chat"), RESPONSES("Responses"),
    EMBEDDINGS("Embeddings"), RERANK("Rerank"), BALANCE("Balance"),
    IMAGE("Image generation"), IMAGE_EDIT("Image editing"),
}

@Serializable
enum class ApiHttpMethod {
    GET, POST, PUT, PATCH, DELETE, HEAD, OPTIONS;

    val requiresBody: Boolean get() = this == POST || this == PUT || this == PATCH
    val allowsBody: Boolean get() = this != GET && this != HEAD
}

@Serializable
data class ApiRoute(val path: String = "", val method: ApiHttpMethod? = null)

@Serializable
data class CustomApiEndpoint(
    val name: String = "",
    val path: String = "",
    val method: ApiHttpMethod = ApiHttpMethod.GET,
    val jsonBody: String = "",
)

@Serializable
data class ApiEndpoints(
    val routes: Map<ApiOperation, ApiRoute> = emptyMap(),
    val custom: List<CustomApiEndpoint> = emptyList(),
)

fun ProviderSetting.withApiEndpoints(value: ApiEndpoints): ProviderSetting = when (this) {
    is ProviderSetting.OpenAI -> copy(apiEndpoints = value)
    is ProviderSetting.Google -> copy(apiEndpoints = value)
    is ProviderSetting.Claude -> copy(apiEndpoints = value)
    is ProviderSetting.Codex -> copy(apiEndpoints = value)
    is ProviderSetting.Grok -> copy(apiEndpoints = value)
    is ProviderSetting.GeminiOAuth -> copy(apiEndpoints = value)
    else -> this
}

/** A leading slash still appends to the API base. Use a full same-origin URL to override that prefix. */
fun resolveApiEndpoint(base: HttpUrl, path: String, modelId: String? = null): HttpUrl {
    val value = path.trim().let {
        if (modelId == null) it else it.replace("{model}", modelId.split('/').joinToString("/") { segment ->
            base.newBuilder().encodedPath("/").addPathSegment(segment).build().encodedPath.removePrefix("/")
        })
    }
    require(value.isNotEmpty() && !value.startsWith("//") && '\\' !in value && '#' !in value) {
        "Enter a relative API path or a full URL on the same provider origin (no fragment)."
    }
    val target = if (value.startsWith("http://", true) || value.startsWith("https://", true)) {
        value.toHttpUrl()
    } else {
        val relativePath = value.substringBefore('?').trimStart('/')
        require(':' !in relativePath.substringBefore('/') || !value.contains("://")) { "Invalid API endpoint scheme" }
        base.newBuilder().encodedPath("${base.encodedPath.trimEnd('/')}/$relativePath").apply {
            if ('?' in value) encodedQuery(value.substringAfter('?'))
        }.build()
    }
    require(target.host == base.host && target.port == base.port && target.scheme == base.scheme &&
        target.username.isEmpty() && target.password.isEmpty()
    ) { "API endpoint must use the provider's origin and must not contain credentials." }
    return target
}

/** Overrides transport only. The caller still owns its payload, authorization, and decoder. */
fun Request.Builder.applyApiRoute(
    provider: ProviderSetting,
    operation: ApiOperation,
    modelId: String? = null,
    baseUrl: String? = null,
    fallback: ApiOperation? = null,
): Request.Builder {
    val routes = provider.apiEndpoints.routes
    val inherited = fallback?.let { routes[it] }
    val override = routes[operation]
    val route = if (override != null) ApiRoute(
        path = override.path.ifBlank { inherited?.path.orEmpty() },
        method = override.method ?: inherited?.method,
    ) else inherited ?: return this
    val original = build()
    if (route.path.isNotBlank()) {
        val base = (baseUrl ?: when (provider) {
            is ProviderSetting.OpenAI -> provider.baseUrl
            is ProviderSetting.Google -> when {
                !provider.vertexAI -> provider.baseUrl
                !provider.useServiceAccount -> "https://aiplatform.googleapis.com/v1"
                else -> "https://aiplatform.googleapis.com/v1/projects/${provider.projectId}/locations/${provider.location}"
            }
            is ProviderSetting.Claude -> provider.baseUrl
            else -> null
        })?.toHttpUrlOrNull()?.takeIf {
            it.scheme == original.url.scheme && it.host == original.url.host && it.port == original.url.port
        } ?: original.url.newBuilder().encodedPath("/").query(null).build()
        val target = resolveApiEndpoint(base, route.path, modelId)
        // Retain caller-owned parameters such as Gemini's alt=sse unless explicitly specified.
        url(target.newBuilder().apply {
            for (i in 0 until original.url.querySize) {
                val name = original.url.queryParameterName(i)
                if (name !in target.queryParameterNames) addQueryParameter(name, original.url.queryParameterValue(i))
            }
        }.build())
    }
    route.method?.let { desired ->
        val body = when {
            !desired.allowsBody -> null // Never move chat or case text into a URL.
            original.body != null -> original.body
            desired.requiresBody -> "{}".toRequestBody("application/json".toMediaType())
            else -> null
        }
        if (body == null) removeHeader("Content-Type")
        method(desired.name, body)
    }
    return this
}
