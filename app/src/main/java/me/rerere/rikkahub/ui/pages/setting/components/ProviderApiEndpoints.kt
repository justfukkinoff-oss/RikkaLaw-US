package me.rerere.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import me.rerere.ai.provider.ApiHttpMethod
import me.rerere.ai.provider.ApiOperation
import me.rerere.ai.provider.ApiRoute
import me.rerere.ai.provider.CustomApiEndpoint
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.resolveApiEndpoint
import me.rerere.ai.provider.withApiEndpoints
import me.rerere.ai.provider.providers.openai.openAiEmbeddingBaseUrl
import me.rerere.common.http.await
import me.rerere.rikkahub.data.datastore.DEFAULT_CLOUDFLARE_PROVIDER_ID
import me.rerere.rikkahub.data.gemini.GEMINI_GENERATE_ENDPOINTS
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

private fun operations(provider: ProviderSetting) = when (provider) {
    is ProviderSetting.OpenAI -> ApiOperation.entries
    is ProviderSetting.Google -> listOf(ApiOperation.MODELS, ApiOperation.CHAT, ApiOperation.STREAM_CHAT, ApiOperation.EMBEDDINGS, ApiOperation.IMAGE)
    is ProviderSetting.Claude -> listOf(ApiOperation.MODELS, ApiOperation.CHAT, ApiOperation.STREAM_CHAT)
    is ProviderSetting.Codex -> listOf(ApiOperation.MODELS, ApiOperation.RESPONSES)
    is ProviderSetting.Grok -> listOf(ApiOperation.MODELS, ApiOperation.RESPONSES, ApiOperation.IMAGE)
    is ProviderSetting.GeminiOAuth -> listOf(ApiOperation.MODELS, ApiOperation.STREAM_CHAT)
    else -> emptyList()
}

private fun apiBase(provider: ProviderSetting): String = when (provider) {
    is ProviderSetting.OpenAI -> openAiEmbeddingBaseUrl(provider.baseUrl).toString()
    is ProviderSetting.Google -> when {
        !provider.vertexAI -> provider.baseUrl
        !provider.useServiceAccount -> "https://aiplatform.googleapis.com/v1"
        else -> "https://aiplatform.googleapis.com/v1/projects/${provider.projectId}/locations/${provider.location}"
    }
    is ProviderSetting.Claude -> provider.baseUrl
    is ProviderSetting.Codex -> "https://chatgpt.com/backend-api/codex"
    is ProviderSetting.Grok -> "https://api.x.ai/v1"
    is ProviderSetting.GeminiOAuth -> GEMINI_GENERATE_ENDPOINTS.first()
    else -> error("This provider runs on-device and has no HTTP API")
}

@Composable
internal fun ProviderApiEndpoints(provider: ProviderSetting, onEdit: (ProviderSetting) -> Unit) {
    val supported = operations(provider)
    if (supported.isEmpty()) return
    val settings = provider.apiEndpoints
    var operation by remember(provider.id) { mutableStateOf(supported.first()) }
    var editing by remember(provider.id) { mutableStateOf(false) }
    var manualIndex by remember(provider.id) { mutableStateOf<Int?>(null) }

    Text("API endpoints", style = MaterialTheme.typography.titleMedium)
    Text("Override a path or HTTP method for a built-in operation. Its request and response format stays the same.")
    val route = settings.routes[operation] ?: ApiRoute()
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ApiMenu(operation.label, supported, { it.label }) { operation = it }
        OutlinedButton(onClick = { editing = true }) { Text("Edit route") }
    }
    Text("${route.method?.name ?: "Default method"} · ${route.path.ifBlank { defaultPath(provider, operation) }}")
    if (editing) {
        var path by remember { mutableStateOf(route.path) }
        var method by remember { mutableStateOf(route.method) }
        var error by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(operation.label) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = path,
                        onValueChange = { path = it; error = null },
                        label = { Text("API path") },
                        placeholder = { Text(defaultPath(provider, operation)) },
                        supportingText = { Text(error ?: "Blank uses provider default. Use a path relative to the base URL, or a full URL on the same origin. {model} inserts the model ID.") },
                        isError = error != null,
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    ApiMenu(method?.name ?: "Default method", listOf(null) + ApiHttpMethod.entries, { it?.name ?: "Default method" }) { method = it }
                    if (method == ApiHttpMethod.GET || method == ApiHttpMethod.HEAD) Text("This method sends no request body.")
                    TextButton(onClick = { path = ""; method = null; error = null }) { Text("Reset to defaults") }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val trimmed = path.trim()
                    val problem = if (trimmed.isBlank()) null else runCatching {
                        resolveApiEndpoint(apiBase(provider).toHttpUrl(), trimmed, "example-model")
                    }.exceptionOrNull()
                    if (problem != null) {
                        error = "Enter a valid path or a full URL on the provider’s origin."
                    } else {
                        val routes = if (trimmed.isBlank() && method == null) settings.routes - operation
                        else settings.routes + (operation to ApiRoute(trimmed, method))
                        onEdit(provider.withApiEndpoints(settings.copy(routes = routes)))
                        editing = false
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } },
        )
    }

    Text("Custom requests", style = MaterialTheme.typography.titleMedium)
    Text("Save and run additional routes with your own JSON. These requests do not use chat messages or documents.")
    settings.custom.forEachIndexed { index, endpoint ->
        OutlinedButton(onClick = { manualIndex = index }) {
            Text("${endpoint.method.name} ${endpoint.name.ifBlank { endpoint.path }}")
        }
    }
    OutlinedButton(onClick = { manualIndex = -1 }) { Text("Add custom request") }
    manualIndex?.let { index ->
        val existing = settings.custom.getOrNull(index)
        val template = if (provider.id == DEFAULT_CLOUDFLARE_PROVIDER_ID && settings.custom.isEmpty()) {
            CustomApiEndpoint(name = "Workers AI model search", path = "../models/search")
        } else CustomApiEndpoint()
        CustomApiEndpointDialog(
            provider, existing ?: template, existing != null,
            onClose = { manualIndex = null },
            onDelete = {
                onEdit(provider.withApiEndpoints(settings.copy(custom = settings.custom.toMutableList().apply { removeAt(index) })))
                manualIndex = null
            },
            onSave = { endpoint ->
                val updated = settings.custom.toMutableList()
                if (existing == null) updated.add(endpoint) else updated[index] = endpoint
                onEdit(provider.withApiEndpoints(settings.copy(custom = updated)))
                manualIndex = null
            },
        )
    }
}

private fun defaultPath(provider: ProviderSetting, operation: ApiOperation): String = when (operation) {
    ApiOperation.MODELS -> if (provider.id == DEFAULT_CLOUDFLARE_PROVIDER_ID) "Built-in model suggestions" else "/models"
    ApiOperation.CHAT -> when (provider) {
        is ProviderSetting.OpenAI -> provider.chatCompletionsPath
        is ProviderSetting.Claude -> "/messages"
        else -> "Provider default"
    }
    ApiOperation.STREAM_CHAT -> when (provider) {
        is ProviderSetting.OpenAI -> "Chat route (unless overridden)"
        is ProviderSetting.Claude -> "Chat route (unless overridden)"
        else -> "Provider default"
    }
    ApiOperation.RESPONSES -> (provider as? ProviderSetting.OpenAI)?.responsesPath ?: "/responses"
    ApiOperation.EMBEDDINGS -> if (provider is ProviderSetting.Google) "/models/{model}:batchEmbedContents" else "/embeddings"
    ApiOperation.RERANK -> "Provider default"
    ApiOperation.IMAGE -> "Provider default"
    ApiOperation.IMAGE_EDIT -> "/images/edits"
    ApiOperation.BALANCE -> provider.balanceOption.apiPath.ifBlank { "Provider default" }
}

@Composable
private fun <T> ApiMenu(label: String, values: List<T>, text: (T) -> String, select: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        OutlinedButton(onClick = { expanded = true }) { Text(label) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            values.forEach { item ->
                DropdownMenuItem(text = { Text(text(item)) }, onClick = { expanded = false; select(item) })
            }
        }
    }
}

@Composable
private fun CustomApiEndpointDialog(
    provider: ProviderSetting,
    initial: CustomApiEndpoint,
    saved: Boolean,
    onClose: () -> Unit,
    onDelete: () -> Unit,
    onSave: (CustomApiEndpoint) -> Unit,
) {
    var draft by remember { mutableStateOf(initial) }
    var result by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Request?>(null) }
    val scope = rememberCoroutineScope()
    val usesManualAuth = provider is ProviderSetting.Codex || provider is ProviderSetting.Grok ||
        provider is ProviderSetting.GeminiOAuth || (provider is ProviderSetting.Google && provider.vertexAI && provider.useServiceAccount)
    fun requestOrNull(): Request? = try {
        buildCustomRequest(provider, draft)
    } catch (error: IllegalArgumentException) {
        result = error.message ?: "Invalid endpoint"
        null
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Custom API request") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (usesManualAuth) Text("Custom requests use manually configured headers, not signed-in account credentials.")
                OutlinedTextField(draft.name, { draft = draft.copy(name = it) }, label = { Text("Name (optional)") }, singleLine = true)
                OutlinedTextField(draft.path, { draft = draft.copy(path = it) }, label = { Text("API path or same-origin URL") }, singleLine = true)
                ApiMenu(draft.method.name, ApiHttpMethod.entries, { it.name }) { draft = draft.copy(method = it) }
                if (draft.method.allowsBody) {
                    OutlinedTextField(draft.jsonBody, { draft = draft.copy(jsonBody = it) }, label = { Text("JSON body") }, minLines = 3, maxLines = 6)
                    Text("Saved bodies are stored in provider settings. Avoid secrets or case text.")
                }
                Row {
                    OutlinedButton(enabled = !sending, onClick = { pending = requestOrNull() }) { Text(if (sending) "Sending…" else "Run request") }
                    if (saved) TextButton(onClick = onDelete, enabled = !sending) { Text("Remove") }
                }
                if (result.isNotBlank()) SelectionContainer { Text(result) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (requestOrNull() != null) onSave(draft.copy(path = draft.path.trim()))
            }, enabled = !sending) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
    pending?.let { request ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Send ${request.method} request?") },
            text = { Text("This sends the configured request to ${request.url.host}. The API may charge for it or change remote data.") },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    sending = true
                    result = ""
                    scope.launch {
                        try {
                            result = customApiClient.newCall(request).await().use { response ->
                                "HTTP ${response.code}\n${response.peekBody(4096).string()}"
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            result = "Request failed. Check the provider URL and your network."
                        } finally {
                            sending = false
                        }
                    }
                }) { Text("Send") }
            },
        )
    }
}

private val customApiClient by lazy {
    OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()
}

internal fun buildCustomRequest(provider: ProviderSetting, endpoint: CustomApiEndpoint): Request {
    val base = apiBase(provider).toHttpUrl()
    if (provider.id == DEFAULT_CLOUDFLARE_PROVIDER_ID && "YOUR_ACCOUNT_ID" in base.encodedPath) {
        throw IllegalArgumentException("Set your Cloudflare Account ID in provider settings first.")
    }
    val builder = Request.Builder().url(resolveApiEndpoint(base, endpoint.path))
    provider.customHeaders.forEach {
        require(it.name.lowercase() !in setOf("host", "content-length", "transfer-encoding", "connection", "upgrade")) {
            "Custom requests cannot override HTTP routing or framing headers."
        }
        builder.addHeader(it.name, it.value)
    }
    val key = when (provider) {
        is ProviderSetting.OpenAI -> provider.apiKey
        is ProviderSetting.Google -> provider.apiKey
        is ProviderSetting.Claude -> provider.apiKey
        else -> ""
    }.split(',', '\n').firstOrNull { it.isNotBlank() }?.trim()
    val headers = builder.build().headers
    if (key != null) when (provider) {
        is ProviderSetting.OpenAI -> if (headers["Authorization"] == null) builder.header("Authorization", "Bearer $key")
        is ProviderSetting.Google -> if (provider.vertexAI) {
            if (!provider.useServiceAccount) builder.url(builder.build().url.newBuilder().setQueryParameter("key", key).build())
        } else if (headers["x-goog-api-key"] == null) {
            builder.header("x-goog-api-key", key)
        }
        is ProviderSetting.Claude -> if (headers["x-api-key"] == null) builder.header("x-api-key", key)
        else -> Unit
    }
    if (provider is ProviderSetting.Claude && headers["anthropic-version"] == null) {
        builder.header("anthropic-version", "2023-06-01")
    }
    val text = endpoint.jsonBody.trim()
    val body = if (endpoint.method.allowsBody && (text.isNotEmpty() || endpoint.method.requiresBody)) {
        val payload = text.ifBlank { "{}" }
        require(runCatching { Json.parseToJsonElement(payload) }.isSuccess) { "Enter a valid JSON body." }
        payload.toRequestBody("application/json".toMediaType())
    } else null
    return builder.method(endpoint.method.name, body).build()
}
