package me.rerere.ai.ui

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import me.rerere.ai.util.json

/**
 * Type-safe schema for [UIMessagePart.metadata]
 *
 * metadata is still [JsonObject] in the serialization layer, here it only provides compile-time types for reading and writing:
 * - Read: `part.metadataAs<ClaudeReasoningMetadata>()?.signature`
 * - Write: `part.metadata = ClaudeReasoningMetadata(signature = ...).toMetadata()`
 *
 * All fields must be nullable and the key must be consistent with historical data (use [SerialName] if necessary),
 * Otherwise, the metadata persisted in the old session will not be parsed
 */
sealed interface PartMetadata

/**
 * Metadata of Claude thinking block, signature needs to be carried when returning
 */
@Serializable
data class ClaudeReasoningMetadata(
    val signature: String? = null,
) : PartMetadata

/**
 * Metadata of OpenAI Responses API reasoning item, you need to carry id and encrypted_content when returning
 */
@Serializable
data class OpenAIReasoningMetadata(
    @SerialName("reasoning_id")
    val reasoningId: String? = null,
    @SerialName("encrypted_content")
    val encryptedContent: String? = null,
) : PartMetadata

/**
 * The wire protocol that the original block of the server tool belongs to has nothing to do with the actual provider brand.
 */
@Serializable
enum class ServerToolProtocol {
    @SerialName("openai_responses")
    OPENAI_RESPONSES,

    @SerialName("anthropic_messages")
    ANTHROPIC_MESSAGES,

    @SerialName("google_generate_content")
    GOOGLE_GENERATE_CONTENT,
}

/**
 * The original protocol block of the Provider server tool.
 *
 * Common fields are stored in [UIMessagePart.ServerTool] itself; the original Provider call/result is additionally retained here for multiple rounds of requests
 *Repost as is. The OpenAI Responses API usually only uses [call], and Claude uses [call] and [result] respectively.
 */
@Serializable
data class ServerToolMetadata(
    @SerialName("server_tool_protocol")
    val protocol: ServerToolProtocol? = null,
    @SerialName("server_tool_call")
    val call: JsonObject? = null,
    @SerialName("server_tool_call_index")
    val callIndex: Int? = null,
    @SerialName("server_tool_result")
    val result: JsonObject? = null,
    @SerialName("server_tool_result_index")
    val resultIndex: Int? = null,
) : PartMetadata

/**
 * The structured reasoning_details of OpenRouter Chat Completions need to be returned as they are when the tool calls the continuation round.
 */
@Serializable
data class OpenRouterReasoningMetadata(
    @SerialName("openrouter_reasoning_details")
    val reasoningDetails: JsonArray? = null,
) : PartMetadata

/**
 * thoughtSignature of Google Gemini component, needs to be carried when returning
 */
@Serializable
data class GoogleThoughtMetadata(
    val thoughtSignature: String? = null,
) : PartMetadata

/**
 * File editing tools (such as workspace_edit_file) output the metadata of the component,
 * Carrying unified diff text for UI rendering diff view, will not be sent to API
 */
@Serializable
data class DiffMetadata(
    val diff: String? = null,
) : PartMetadata

/**
 * Parse metadata into typed [PartMetadata], return null when parsing fails or metadata is null
 *
 * Since json is configured with ignoreUnknownKeys, the metadata of different providers do not interfere with each other.
 * (For example, after switching providers, the reasoning metadata written by OpenAI will not affect Claude's parsing)
 */
inline fun <reified T : PartMetadata> UIMessagePart.metadataAs(): T? = metadata?.let {
    runCatching { json.decodeFromJsonElement<T>(it) }.getOrNull()
}

/**
 * Encode typed [PartMetadata] to metadata [JsonObject]
 *
 * Since json is configured with explicitNulls = false, fields with null values ​​will not be written.
 */
inline fun <reified T : PartMetadata> T.toMetadata(): JsonObject =
    json.encodeToJsonElement(this).jsonObject
