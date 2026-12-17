package me.rerere.rikkalaw.data.ai.mcp

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TAG = "McpOAuthDiscovery"

/** MCP authorization specification-specific resource server and authorization server metadata discovery. */
internal class McpOAuthDiscoveryClient(
    private val httpClient: OkHttpClient,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Serializable
    data class ProtectedResourceMetadata(
        val resource: String? = null,
        @SerialName("authorization_servers") val authorizationServers: List<String> = emptyList(),
        @SerialName("scopes_supported") val scopesSupported: List<String>? = null,
    )

    @Serializable
    data class AuthorizationServerMetadata(
        val issuer: String? = null,
        @SerialName("authorization_endpoint") val authorizationEndpoint: String? = null,
        @SerialName("token_endpoint") val tokenEndpoint: String? = null,
        @SerialName("registration_endpoint") val registrationEndpoint: String? = null,
        @SerialName("scopes_supported") val scopesSupported: List<String>? = null,
        @SerialName("code_challenge_methods_supported") val codeChallengeMethodsSupported: List<String>? = null,
        @SerialName("client_id_metadata_document_supported") val clientIdMetadataDocumentSupported: Boolean = false,
    )

    /**
     * Prioritize location based on resource_metadata in MCP Server 401 response and return to RFC 9728
     * well-known paths.
     */
    suspend fun discoverProtectedResource(serverUrl: String): ProtectedResourceMetadata =
        withContext(Dispatchers.IO) {
            val candidates = buildList {
                probeResourceMetadataUrl(serverUrl)?.let { add(it) }
                addAll(wellKnownProtectedResourceUrls(serverUrl))
            }.distinct()
            for (url in candidates) {
                val metadata = runCatching { getJson<ProtectedResourceMetadata>(url) }.getOrNull()
                if (metadata != null && metadata.authorizationServers.isNotEmpty()) {
                    Log.i(TAG, "Protected resource metadata: $url -> ${metadata.authorizationServers}")
                    return@withContext metadata
                }
            }
            error("No OAuth protected resource metadata found for $serverUrl")
        }

    /** Try RFC 8414 and OIDC Discovery's well-known paths in that order. */
    suspend fun discoverAuthorizationServer(issuer: String): AuthorizationServerMetadata =
        withContext(Dispatchers.IO) {
            for (url in wellKnownAuthorizationServerUrls(issuer)) {
                val metadata = runCatching { getJson<AuthorizationServerMetadata>(url) }.getOrNull()
                if (metadata?.authorizationEndpoint != null && metadata.tokenEndpoint != null) {
                    Log.i(TAG, "Authorization server metadata: $url")
                    return@withContext metadata
                }
            }
            error("No OAuth authorization server metadata found for $issuer")
        }

    private suspend fun probeResourceMetadataUrl(serverUrl: String): String? {
        // Many Streamable-HTTP servers only challenge a JSON-RPC POST, so try GET then POST.
        val get = Request.Builder()
            .url(serverUrl)
            .header("Accept", "application/json, text/event-stream")
            .get()
            .build()
        val post = Request.Builder()
            .url(serverUrl)
            .header("Accept", "application/json, text/event-stream")
            .post(
                INITIALIZE_PROBE.toRequestBody("application/json".toMediaType())
            )
            .build()
        for (request in listOf(get, post)) {
            val found = runCatching {
                executeRaw(request).use { response ->
                    if (response.code != 401 && response.code != 403) return@use null
                    response.headers("WWW-Authenticate").firstNotNullOfOrNull { header ->
                        RESOURCE_METADATA_REGEX.find(header)?.groupValues?.getOrNull(1)
                    }
                }
            }.getOrNull()
            if (found != null) return found
        }
        return null
    }

    private fun wellKnownProtectedResourceUrls(serverUrl: String): List<String> {
        val url = serverUrl.toHttpUrlOrNull() ?: return emptyList()
        val origin = "${url.scheme}://${url.host}${portSuffix(url)}"
        val path = url.encodedPath.trimEnd('/')
        return buildList {
            if (path.isNotEmpty() && path != "/") {
                add("$origin/.well-known/oauth-protected-resource$path")
            }
            add("$origin/.well-known/oauth-protected-resource")
        }.distinct()
    }

    private fun wellKnownAuthorizationServerUrls(issuer: String): List<String> {
        val url = issuer.toHttpUrlOrNull() ?: return emptyList()
        val origin = "${url.scheme}://${url.host}${portSuffix(url)}"
        val path = url.encodedPath.trimEnd('/')
        return buildList {
            if (path.isNotEmpty() && path != "/") {
                add("$origin/.well-known/oauth-authorization-server$path")
                add("$origin/.well-known/openid-configuration$path")
                add("$origin$path/.well-known/openid-configuration")
            }
            add("$origin/.well-known/oauth-authorization-server")
            add("$origin/.well-known/openid-configuration")
        }.distinct()
    }

    private fun portSuffix(url: HttpUrl): String {
        val defaultPort = HttpUrl.defaultPort(url.scheme)
        return if (url.port == defaultPort) "" else ":${url.port}"
    }

    private suspend inline fun <reified T> getJson(url: String): T {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build()
        val text = execute(request)
        return json.decodeFromString(text)
    }

    private suspend fun execute(request: Request): String {
        executeRaw(request).use { response ->
            val body = response.body.string()
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code} for ${request.url}: ${body.take(300)}")
            }
            return body
        }
    }

    private suspend fun executeRaw(request: Request): Response =
        suspendCancellableCoroutine { continuation ->
            val call = httpClient.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    if (continuation.isActive) continuation.resume(response) else response.close()
                }
            })
        }

    companion object {
        private val RESOURCE_METADATA_REGEX = Regex("resource_metadata=\"?([^\",\\s]+)\"?")
        private const val INITIALIZE_PROBE =
            "{\"jsonrpc\":\"2.0\",\"id\":0,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-06-18\"," +
                "\"capabilities\":{},\"clientInfo\":{\"name\":\"RikkaLaw\",\"version\":\"1\"}}}"

        /** Server origin, used as an authorization server issuer when protected resource metadata is not provided. */
        fun serverOrigin(serverUrl: String): String? {
            val url = serverUrl.toHttpUrlOrNull() ?: return null
            val defaultPort = HttpUrl.defaultPort(url.scheme)
            val port = if (url.port == defaultPort) "" else ":${url.port}"
            return "${url.scheme}://${url.host}$port"
        }

        /** The canonical resource URI used by RFC 8707 and the MCP specification. */
        fun canonicalResource(serverUrl: String): String {
            val url = serverUrl.toHttpUrlOrNull() ?: return serverUrl
            val canonical = url.newBuilder().fragment(null).build().toString()
            // Root path without trailing slash (e.g. https://mcp.mongodb.com), the resource remains consistent with the resource declared by the resource server
            return if (url.encodedPath == "/" && url.query == null) canonical.removeSuffix("/") else canonical
        }
    }
}
